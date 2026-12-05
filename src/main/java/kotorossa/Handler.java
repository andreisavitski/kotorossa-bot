package kotorossa;

import lombok.extern.slf4j.Slf4j;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
public final class Handler {
    private static final int MAX_TITLE = 500;
    private static final String BUY_BUTTON = "🛒 Покупки";
    private static final String PLAN_BUTTON = "📋 Дела";
    private final Store store;
    private final TelegramApi api;
    private final Set<Long> allowed;
    private final Map<Long, Pending> pending = new ConcurrentHashMap<>();
    private final Map<Long, Long> deleting = new ConcurrentHashMap<>();

    public Handler(Store store, TelegramApi api, Set<Long> allowed) {
        this.store = store;
        this.api = api;
        this.allowed = Set.copyOf(allowed);
    }

    public void handle(TelegramApi.Incoming update) throws IOException, InterruptedException {
        if (!allowed.contains(update.userId())) return;
        if (update.callbackId() != null) handleCallback(update);
        else if (update.text() != null) handleText(update.chatId(), update.userId(), update.text());
    }

    private void handleText(long chatId, long userId, String raw) throws IOException, InterruptedException {
        String text = raw.trim();

        // Menu buttons must work even while a title is being requested.
        if (text.equals(BUY_BUTTON) || text.equals(PLAN_BUTTON)) {
            pending.remove(userId);
            Kind kind = text.equals(BUY_BUTTON) ? Kind.BUY : Kind.PLAN;
            api.sendMessageWithMenu(chatId, kind == Kind.BUY ? "Открываю покупки." : "Открываю дела.");
            registerChat(chatId, kind);
            refreshAll(kind);
            return;
        }

        Pending action = pending.remove(userId);
        if (action != null) {
            if (text.isEmpty() || text.length() > MAX_TITLE) {
                pending.put(userId, action);
                api.sendMessage(chatId, text.isEmpty() ? "Название не должно быть пустым." : "Максимум 500 символов.", List.of());
                return;
            }
            if (action.entryId() == null) {
                store.add(action.kind(), text, Priority.NORMAL, userId);
                api.sendMessage(chatId, "Добавлено: " + text, List.of());
            } else {
                Entry old = store.find(action.entryId());
                if (old != null) {
                    store.update(old.id(), text, old.priority());
                    api.sendMessage(chatId, "Название изменено.", List.of());
                }
            }
            refreshAll(action.kind());
            return;
        }

        if (text.equals("/start") || text.equals("/help")) {
            registerChat(chatId);
            api.sendMessageWithMenu(chatId,
                    "Это общие семейные списки. Выберите «Покупки» или «Дела» на клавиатуре внизу чата. "
                            + "Изменения автоматически видны в обоих чатах.");
            refreshAll();
            return;
        }

        String command = firstWord(text);
        if (isCommand(command, "/buy") || isCommand(command, "/plan")) {
            Kind kind = isCommand(command, "/buy") ? Kind.BUY : Kind.PLAN;
            String title = text.substring(command.length()).trim();
            if (title.isEmpty()) {
                api.sendMessageWithMenu(chatId, kind == Kind.BUY ? "Открываю покупки." : "Открываю дела.");
                registerChat(chatId, kind);
                refreshAll(kind);
                return;
            }

            Priority priority = Priority.NORMAL;
            if (title.startsWith("!")) {
                priority = Priority.HIGH;
                title = title.substring(1).trim();
            } else if (title.startsWith("~")) {
                priority = Priority.LOW;
                title = title.substring(1).trim();
            }

            if (!title.isEmpty() && title.length() <= MAX_TITLE) {
                store.add(kind, title, priority, userId);
                api.sendMessageWithMenu(chatId, "Добавлено: " + title);
                registerChat(chatId, kind);
                refreshAll(kind);
            } else {
                api.sendMessageWithMenu(chatId, "Использование: /buy молоко или /plan позвонить");
            }
        }
    }

    private String firstWord(String text) {
        int separator = text.indexOf(' ');
        return separator < 0 ? text : text.substring(0, separator);
    }

    private boolean isCommand(String value, String command) {
        return value.equals(command) || value.startsWith(command + "@");
    }

    private void handleCallback(TelegramApi.Incoming update) throws IOException, InterruptedException {
        api.answerCallback(update.callbackId());
        String[] parts = (update.callbackData() == null ? "" : update.callbackData()).split(":");
        if (parts.length < 2) return;

        switch (parts[0]) {
            case "a" -> {
                Kind kind = Kind.fromDb(parts[1]);
                pending.put(update.userId(), new Pending(kind, null));
                api.sendMessage(update.chatId(), "Напишите название новой записи (до 500 символов).", List.of());
            }
            case "x" -> {
                long id = Long.parseLong(parts[1]);
                Entry entry = store.find(id);
                if (entry != null) { store.delete(id); refreshAll(entry.kind()); }
            }
            case "d" -> {
                long id = Long.parseLong(parts[1]);
                Entry entry = store.find(id);
                if (entry != null) {
                    deleting.put(update.userId(), id);
                    api.sendMessage(update.chatId(), "Удалить «" + entry.title() + "»?", List.of(List.of(
                            new TelegramApi.Button("Да, удалить", "y:" + id),
                            new TelegramApi.Button("Отмена", "n:" + id))));
                }
            }
            case "y" -> {
                long id = Long.parseLong(parts[1]);
                if (deleting.remove(update.userId(), id)) {
                    Entry entry = store.find(id);
                    store.delete(id);
                    if (entry != null) refreshAll(entry.kind());
                }
            }
            case "n" -> deleting.remove(update.userId(), Long.parseLong(parts[1]));
            case "e" -> {
                long id = Long.parseLong(parts[1]);
                Entry entry = store.find(id);
                if (entry != null) {
                    pending.put(update.userId(), new Pending(entry.kind(), id));
                    api.sendMessage(update.chatId(), "Пришлите новое название для «" + entry.title() + "».", List.of());
                }
            }
            case "p" -> {
                long id = Long.parseLong(parts[1]);
                Entry entry = store.find(id);
                if (entry != null) {
                    store.updatePriority(id, Priority.fromCode(Integer.parseInt(parts[2])));
                    refreshAll(entry.kind());
                }
            }
            case "r" -> refreshAll();
            default -> log.debug("Неизвестное действие: {}", update.callbackData());
        }
    }

    private void registerChat(long chatId) throws IOException, InterruptedException {
        for (Kind kind : Kind.values()) registerChat(chatId, kind);
    }

    private void registerChat(long chatId, Kind kind) throws IOException, InterruptedException {
        boolean exists = store.listMessages(kind).stream().anyMatch(message -> message.chatId() == chatId);
        if (!exists) {
            int messageId = api.sendMessage(chatId, render(kind), keyboard(kind));
            store.saveListMessage(chatId, kind, messageId);
        }
    }

    private void refreshAll() throws IOException, InterruptedException {
        for (Kind kind : Kind.values()) refreshAll(kind);
    }

    private void refreshAll(Kind kind) throws IOException, InterruptedException {
        String text = render(kind);
        List<List<TelegramApi.Button>> buttons = keyboard(kind);
        for (ListMessage message : store.listMessages(kind)) {
            try {
                api.editMessage(message.chatId(), message.messageId(), text, buttons);
            } catch (IOException e) {
                log.warn("Не удалось отредактировать список в чате {}. Создаю новое сообщение.", message.chatId());
                int newId = api.sendMessage(message.chatId(), text, buttons);
                store.saveListMessage(message.chatId(), kind, newId);
            }
        }
    }

    private String render(Kind kind) {
        List<Entry> entries = store.open(kind);
        StringBuilder text = new StringBuilder(kind == Kind.BUY ? "🛒 Покупки" : "📋 Дела");
        if (entries.isEmpty()) text.append("\n\nПока пусто.");
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            text.append("\n").append(i + 1).append(". ").append(entry.priority().mark()).append(" ").append(entry.title());
        }
        return text.toString();
    }

    private List<List<TelegramApi.Button>> keyboard(Kind kind) {
        List<List<TelegramApi.Button>> rows = new ArrayList<>();
        for (Entry entry : store.open(kind)) {
            rows.add(List.of(
                    new TelegramApi.Button("✓ Куплено/сделано", "x:" + entry.id()),
                    new TelegramApi.Button("✏️", "e:" + entry.id()),
                    new TelegramApi.Button("🗑", "d:" + entry.id())));
            rows.add(List.of(
                    new TelegramApi.Button("🔴", "p:" + entry.id() + ":1"),
                    new TelegramApi.Button("🟡", "p:" + entry.id() + ":2"),
                    new TelegramApi.Button("🟢", "p:" + entry.id() + ":3")));
        }
        rows.add(List.of(
                new TelegramApi.Button("➕ Добавить", "a:" + kind.db()),
                new TelegramApi.Button("↻ Обновить", "r:all")));
        return rows;
    }

    private record Pending(Kind kind, Long entryId) {}
}
