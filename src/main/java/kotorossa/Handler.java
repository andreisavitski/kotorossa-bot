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

    private final Store store;
    private final TelegramApi api;
    private final Set<Long> allowedUserIds;
    private final Map<Long, Pending> pendingActions = new ConcurrentHashMap<>();
    private final Map<Long, Kind> selectedLists = new ConcurrentHashMap<>();

    public Handler(Store store, TelegramApi api, Set<Long> allowedUserIds) {
        this.store = store;
        this.api = api;
        this.allowedUserIds = Set.copyOf(allowedUserIds);
    }

    public void handle(TelegramApi.Incoming update) throws IOException, InterruptedException {
        if (!allowedUserIds.contains(update.userId())) {
            if (update.callbackId() != null) api.answerCallback(update.callbackId());
            return;
        }

        if (update.callbackId() != null) {
            handleCallback(update);
        } else if (update.text() != null) {
            boolean shouldDeleteInput = pendingActions.containsKey(update.userId())
                    || isKnownCommand(update.text().trim());
            try {
                handleText(update.chatId(), update.userId(), update.text());
            } finally {
                if (shouldDeleteInput) {
                    // In private chats the bot can remove a command or text that was just processed.
                    try {
                        api.deleteMessage(update.chatId(), update.messageId());
                    } catch (IOException e) {
                        log.debug("Не удалось удалить обработанное сообщение {}", update.messageId(), e);
                    }
                }
            }
        }
    }

    private void handleText(long chatId, long userId, String rawText)
            throws IOException, InterruptedException {
        String text = rawText.trim();

        if (text.equals("/start") || text.equals("/help")) {
            pendingActions.remove(userId);
            showMain(chatId);
            return;
        }
        if (text.equals("/cancel")) {
            pendingActions.remove(userId);
            showCurrentListOrMain(chatId);
            return;
        }
        if (isCommand(text, "/buy")) {
            pendingActions.remove(userId);
            showList(chatId, Kind.BUY);
            return;
        }
        if (isCommand(text, "/plan")) {
            pendingActions.remove(userId);
            showList(chatId, Kind.PLAN);
            return;
        }

        Pending pending = pendingActions.get(userId);
        if (pending == null) return;

        switch (pending.action()) {
            case ADD_TITLE -> handleNewTitle(chatId, userId, pending, text);
            case EDIT_TITLE -> handleEditedTitle(chatId, userId, pending, text);
            case ADD_PRIORITY -> showScreen(chatId,
                    "Выберите приоритет для записи:\\n\\n" + pending.title(),
                    priorityKeyboard("newp:"));
        }
    }

    private void handleNewTitle(long chatId, long userId, Pending pending, String title)
            throws IOException, InterruptedException {
        if (!isValidTitle(title)) {
            showScreen(chatId,
                    "Название должно содержать от 1 до " + MAX_TITLE + " символов. Попробуйте ещё раз.",
                    cancelKeyboard());
            return;
        }

        pendingActions.put(userId, new Pending(Action.ADD_PRIORITY, pending.kind(), null, title));
        showScreen(chatId,
                "Выберите приоритет для записи:\n\n" + title,
                priorityKeyboard("newp:"));
    }

    private void handleEditedTitle(long chatId, long userId, Pending pending, String title)
            throws IOException, InterruptedException {
        if (!isValidTitle(title)) {
            showScreen(chatId,
                    "Название должно содержать от 1 до " + MAX_TITLE + " символов. Попробуйте ещё раз.",
                    cancelKeyboard());
            return;
        }

        Entry entry = store.find(pending.entryId());
        pendingActions.remove(userId);
        if (entry == null) {
            showCurrentListOrMain(chatId);
            return;
        }

        store.update(entry.id(), title, entry.priority());
        showList(chatId, entry.kind());
        refreshOtherChats(chatId, entry.kind());
    }

    private void handleCallback(TelegramApi.Incoming update) throws IOException, InterruptedException {
        api.answerCallback(update.callbackId());
        String[] parts = update.callbackData() == null ? new String[0] : update.callbackData().split(":");
        if (parts.length == 0) return;

        try {
            switch (parts[0]) {
                case "menu" -> {
                    pendingActions.remove(update.userId());
                    showMain(update.chatId());
                }
                case "list" -> openListCallback(update, parts);
                case "add" -> startAdding(update);
                case "cancel" -> {
                    pendingActions.remove(update.userId());
                    showCurrentListOrMain(update.chatId());
                }
                case "newp" -> addWithPriority(update, parts);
                case "entry" -> showEntry(update, parts);
                case "edit" -> startEditing(update, parts);
                case "priority" -> showPriorityChoices(update, parts);
                case "setp" -> changePriority(update, parts);
                case "delete" -> askDeleteConfirmation(update, parts);
                case "confirm" -> confirmDelete(update, parts);
                default -> log.debug("Неизвестное действие Telegram: {}", update.callbackData());
            }
        } catch (IllegalArgumentException e) {
            log.warn("Некорректный callback Telegram: {}", update.callbackData());
        }
    }

    private void openListCallback(TelegramApi.Incoming update, String[] parts)
            throws IOException, InterruptedException {
        if (parts.length != 2) return;
        pendingActions.remove(update.userId());
        showList(update.chatId(), Kind.fromDb(parts[1]));
    }

    private void startAdding(TelegramApi.Incoming update) throws IOException, InterruptedException {
        Kind kind = selectedLists.get(update.chatId());
        if (kind == null) {
            showMain(update.chatId());
            return;
        }

        pendingActions.put(update.userId(), new Pending(Action.ADD_TITLE, kind, null, null));
        showScreen(update.chatId(),
                "Введите название новой записи (до " + MAX_TITLE + " символов).",
                cancelKeyboard());
    }

    private void addWithPriority(TelegramApi.Incoming update, String[] parts)
            throws IOException, InterruptedException {
        if (parts.length != 2) return;
        Pending pending = pendingActions.get(update.userId());
        if (pending == null || pending.action() != Action.ADD_PRIORITY) return;

        Priority priority = Priority.fromCode(Integer.parseInt(parts[1]));
        store.add(pending.kind(), pending.title(), priority, update.userId());
        pendingActions.remove(update.userId());
        showList(update.chatId(), pending.kind());
        refreshOtherChats(update.chatId(), pending.kind());
    }

    private void showEntry(TelegramApi.Incoming update, String[] parts)
            throws IOException, InterruptedException {
        if (parts.length != 2) return;
        Entry entry = store.find(Long.parseLong(parts[1]));
        if (entry == null) {
            showCurrentListOrMain(update.chatId());
            return;
        }

        selectedLists.put(update.chatId(), entry.kind());
        showScreen(update.chatId(),
                "📝 " + entry.title() + "\n\nПриоритет: " + entry.priority().mark() + " " + priorityName(entry.priority()),
                entryKeyboard(entry));
    }

    private void startEditing(TelegramApi.Incoming update, String[] parts)
            throws IOException, InterruptedException {
        if (parts.length != 2) return;
        Entry entry = store.find(Long.parseLong(parts[1]));
        if (entry == null) {
            showCurrentListOrMain(update.chatId());
            return;
        }

        pendingActions.put(update.userId(), new Pending(Action.EDIT_TITLE, entry.kind(), entry.id(), null));
        selectedLists.put(update.chatId(), entry.kind());
        showScreen(update.chatId(),
                "Введите новое название для записи:\n\n" + entry.title(),
                cancelKeyboard());
    }

    private void showPriorityChoices(TelegramApi.Incoming update, String[] parts)
            throws IOException, InterruptedException {
        if (parts.length != 2) return;
        Entry entry = store.find(Long.parseLong(parts[1]));
        if (entry == null) {
            showCurrentListOrMain(update.chatId());
            return;
        }

        showScreen(update.chatId(),
                "Выберите новый приоритет для записи:\n\n" + entry.title(),
                priorityKeyboard("setp:" + entry.id() + ":"));
    }

    private void changePriority(TelegramApi.Incoming update, String[] parts)
            throws IOException, InterruptedException {
        if (parts.length != 3) return;
        long id = Long.parseLong(parts[1]);
        Entry entry = store.find(id);
        if (entry == null) {
            showCurrentListOrMain(update.chatId());
            return;
        }

        store.updatePriority(id, Priority.fromCode(Integer.parseInt(parts[2])));
        showList(update.chatId(), entry.kind());
        refreshOtherChats(update.chatId(), entry.kind());
    }

    private void askDeleteConfirmation(TelegramApi.Incoming update, String[] parts)
            throws IOException, InterruptedException {
        if (parts.length != 2) return;
        Entry entry = store.find(Long.parseLong(parts[1]));
        if (entry == null) {
            showCurrentListOrMain(update.chatId());
            return;
        }

        showScreen(update.chatId(),
                "Удалить запись без возможности восстановления?\n\n" + entry.title(),
                List.of(List.of(
                        new TelegramApi.Button("🗑 Да, удалить", "confirm:" + entry.id()),
                        new TelegramApi.Button("Отмена", "entry:" + entry.id()))));
    }

    private void confirmDelete(TelegramApi.Incoming update, String[] parts)
            throws IOException, InterruptedException {
        if (parts.length != 2) return;
        long id = Long.parseLong(parts[1]);
        Entry entry = store.find(id);
        if (entry == null) {
            showCurrentListOrMain(update.chatId());
            return;
        }

        store.delete(id);
        showList(update.chatId(), entry.kind());
        refreshOtherChats(update.chatId(), entry.kind());
    }

    private void showMain(long chatId) throws IOException, InterruptedException {
        selectedLists.remove(chatId);
        showScreen(chatId, "🏠 Главное меню\n\nВыберите список:", mainKeyboard());
    }

    private void showList(long chatId, Kind kind) throws IOException, InterruptedException {
        selectedLists.put(chatId, kind);
        List<Entry> entries = store.open(kind);
        StringBuilder text = new StringBuilder(kind == Kind.BUY ? "🛒 Покупки" : "📋 Дела");
        List<List<TelegramApi.Button>> keyboard = new ArrayList<>();

        if (entries.isEmpty()) {
            text.append("\n\nПока пусто.");
        } else {
            for (int i = 0; i < entries.size(); i++) {
                Entry entry = entries.get(i);
                text.append("\n").append(i + 1).append(". ")
                        .append(entry.priority().mark()).append(" ").append(entry.title());
                keyboard.add(List.of(new TelegramApi.Button(
                        entry.priority().mark() + " " + shortTitle(entry.title()),
                        "entry:" + entry.id())));
            }
        }

        keyboard.add(List.of(new TelegramApi.Button("➕ Добавить", "add")));
        keyboard.add(List.of(new TelegramApi.Button("⬅️ К спискам", "menu")));
        showScreen(chatId, text.toString(), keyboard);
    }

    private void showCurrentListOrMain(long chatId) throws IOException, InterruptedException {
        Kind kind = selectedLists.get(chatId);
        if (kind == null) showMain(chatId);
        else showList(chatId, kind);
    }

    private void showScreen(long chatId, String text, List<List<TelegramApi.Button>> keyboard)
            throws IOException, InterruptedException {
        Integer messageId = store.activeMessageId(chatId);
        if (messageId != null) {
            try {
                api.editMessage(chatId, messageId, text, keyboard);
                return;
            } catch (IOException e) {
                if (!isUnavailableMessageError(e)) throw e;
                log.info("Активное сообщение в чате {} недоступно. Создаю новое.", chatId);
            }
        }

        removePreviousListMessages(chatId);
        int newMessageId = api.sendMessage(chatId, text, keyboard);
        store.saveActiveMessageId(chatId, newMessageId);
    }

    private void removePreviousListMessages(long chatId) throws InterruptedException {
        for (ListMessage oldMessage : store.listMessagesForChat(chatId)) {
            try {
                api.deleteMessage(chatId, oldMessage.messageId());
            } catch (IOException e) {
                log.debug("Не удалось удалить старое сообщение списка {}", oldMessage.messageId(), e);
            }
        }
        store.clearListMessages(chatId);
    }

    private void refreshOtherChats(long currentChatId, Kind kind) throws IOException, InterruptedException {
        for (ActiveMessage active : store.activeMessages()) {
            if (active.chatId() == currentChatId || selectedLists.get(active.chatId()) != kind) continue;
            showList(active.chatId(), kind);
        }
    }

    private List<List<TelegramApi.Button>> mainKeyboard() {
        return List.of(
                List.of(new TelegramApi.Button("🛒 Покупки", "list:buy")),
                List.of(new TelegramApi.Button("📋 Дела", "list:plan")));
    }

    private List<List<TelegramApi.Button>> entryKeyboard(Entry entry) {
        return List.of(
                List.of(new TelegramApi.Button("✏️ Изменить название", "edit:" + entry.id())),
                List.of(new TelegramApi.Button("🎯 Изменить приоритет", "priority:" + entry.id())),
                List.of(new TelegramApi.Button("🗑 Удалить", "delete:" + entry.id())),
                List.of(new TelegramApi.Button("⬅️ Назад к списку", "list:" + entry.kind().db())));
    }

    private List<List<TelegramApi.Button>> priorityKeyboard(String prefix) {
        return List.of(
                List.of(new TelegramApi.Button("🔴 Высокий", prefix + "1")),
                List.of(new TelegramApi.Button("🟡 Обычный", prefix + "2")),
                List.of(new TelegramApi.Button("🟢 Низкий", prefix + "3")),
                List.of(new TelegramApi.Button("Отмена", "cancel")));
    }

    private List<List<TelegramApi.Button>> cancelKeyboard() {
        return List.of(List.of(new TelegramApi.Button("Отмена", "cancel")));
    }

    private String shortTitle(String title) {
        return title.length() <= 48 ? title : title.substring(0, 45) + "...";
    }

    private String priorityName(Priority priority) {
        return switch (priority) {
            case HIGH -> "Высокий";
            case NORMAL -> "Обычный";
            case LOW -> "Низкий";
        };
    }

    private boolean isUnavailableMessageError(IOException exception) {
        String message = exception.getMessage();
        return message != null && (
                message.contains("message to edit not found")
                        || message.contains("message can't be edited")
                        || message.contains("message identifier is not specified")
                        || message.contains("message to edit not found"));
    }

    private boolean isValidTitle(String title) {
        return title != null && !title.isBlank() && title.length() <= MAX_TITLE;
    }

    private boolean isKnownCommand(String text) {
        return text.equals("/start") || text.equals("/help") || text.equals("/cancel")
                || isCommand(text, "/buy") || isCommand(text, "/plan");
    }

    private boolean isCommand(String text, String command) {
        return text.equals(command) || text.startsWith(command + "@") || text.startsWith(command + " ");
    }

    private enum Action {
        ADD_TITLE,
        ADD_PRIORITY,
        EDIT_TITLE
    }

    private record Pending(Action action, Kind kind, Long entryId, String title) {
    }
}
