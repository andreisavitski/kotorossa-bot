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
    private static final String ADD_BUTTON = "➕ Добавить";
    private static final String BACK_BUTTON = "⬅️ К спискам";

    private final Store store;
    private final TelegramApi api;
    private final Set<Long> allowedUserIds;
    private final Map<Long, Pending> pendingActions = new ConcurrentHashMap<>();
    private final Map<Long, Long> pendingDeletions = new ConcurrentHashMap<>();
    private final Map<Long, Kind> selectedLists = new ConcurrentHashMap<>();

    public Handler(Store store, TelegramApi api, Set<Long> allowedUserIds) {
        this.store = store;
        this.api = api;
        this.allowedUserIds = Set.copyOf(allowedUserIds);
    }

    public void handle(TelegramApi.Incoming update) throws IOException, InterruptedException {
        if (!allowedUserIds.contains(update.userId())) {
            return;
        }

        if (update.callbackId() != null) {
            handleCallback(update);
        } else if (update.text() != null) {
            handleText(update.chatId(), update.userId(), update.text());
        }
    }

    private void handleText(long chatId, long userId, String rawText)
            throws IOException, InterruptedException {
        String text = rawText.trim();

        // Navigation and commands must be handled before pending text input.
        if (text.equals(BUY_BUTTON)) {
            openList(chatId, userId, Kind.BUY);
            return;
        }
        if (text.equals(PLAN_BUTTON)) {
            openList(chatId, userId, Kind.PLAN);
            return;
        }
        if (text.equals(ADD_BUTTON)) {
            startAdding(chatId, userId);
            return;
        }
        if (text.equals(BACK_BUTTON) || text.equals("/start") || text.equals("/help")) {
            showMainKeyboard(chatId, userId);
            return;
        }
        if (text.equals("/cancel")) {
            pendingActions.remove(userId);
            api.sendMessageWithReplyKeyboard(chatId, "Текущее действие отменено.", keyboardFor(userId));
            return;
        }

        String command = firstWord(text);
        if (isCommand(command, "/buy")) {
            openList(chatId, userId, Kind.BUY);
            return;
        }
        if (isCommand(command, "/plan")) {
            openList(chatId, userId, Kind.PLAN);
            return;
        }

        if (text.startsWith("/")) {
            api.sendMessageWithReplyKeyboard(chatId, "Неизвестная команда. Используйте /start.", mainKeyboard());
            return;
        }

        Pending pending = pendingActions.get(userId);
        if (pending == null) {
            return;
        }

        switch (pending.action()) {
            case ADD_TITLE -> handleNewTitle(chatId, userId, pending, text);
            case ADD_PRIORITY -> api.sendMessage(chatId, "Выберите приоритет кнопкой выше.", priorityKeyboard("newp:"));
            case EDIT_TITLE -> handleEditedTitle(chatId, userId, pending, text);
        }
    }

    private void showMainKeyboard(long chatId, long userId) throws IOException, InterruptedException {
        pendingActions.remove(userId);
        selectedLists.remove(userId);
        api.sendMessageWithReplyKeyboard(
                chatId,
                "Выберите список: покупки или дела.",
                mainKeyboard());
    }

    private void openList(long chatId, long userId, Kind kind) throws IOException, InterruptedException {
        pendingActions.remove(userId);
        selectedLists.put(userId, kind);

        String title = kind == Kind.BUY ? "🛒 Открыты покупки." : "📋 Открыты дела.";
        api.sendMessageWithReplyKeyboard(chatId, title, listKeyboard());

        ensureListMessage(chatId, kind);
        refreshAll(kind);
    }

    private void startAdding(long chatId, long userId) throws IOException, InterruptedException {
        Kind kind = selectedLists.get(userId);
        if (kind == null) {
            api.sendMessageWithReplyKeyboard(chatId, "Сначала выберите покупки или дела.", mainKeyboard());
            return;
        }

        pendingActions.put(userId, new Pending(Action.ADD_TITLE, kind, null, null));
        api.sendMessageWithReplyKeyboard(
                chatId,
                "Введите название новой записи (до " + MAX_TITLE + " символов). Для отмены нажмите «К спискам» или отправьте /cancel.",
                listKeyboard());
    }

    private void handleNewTitle(long chatId, long userId, Pending pending, String title)
            throws IOException, InterruptedException {
        if (!isValidTitle(title)) {
            api.sendMessageWithReplyKeyboard(
                    chatId,
                    "Название должно содержать от 1 до " + MAX_TITLE + " символов. Попробуйте ещё раз.",
                    listKeyboard());
            return;
        }

        pendingActions.put(userId, new Pending(Action.ADD_PRIORITY, pending.kind(), null, title));
        api.sendMessage(
                chatId,
                "Выберите приоритет для «" + title + "»:",
                priorityKeyboard("newp:"));
    }

    private void handleEditedTitle(long chatId, long userId, Pending pending, String title)
            throws IOException, InterruptedException {
        if (!isValidTitle(title)) {
            api.sendMessageWithReplyKeyboard(
                    chatId,
                    "Название должно содержать от 1 до " + MAX_TITLE + " символов. Попробуйте ещё раз.",
                    listKeyboard());
            return;
        }

        Entry entry = store.find(pending.entryId());
        pendingActions.remove(userId);
        if (entry == null) {
            api.sendMessageWithReplyKeyboard(chatId, "Эта запись уже недоступна.", listKeyboard());
            return;
        }

        store.update(entry.id(), title, entry.priority());
        api.sendMessageWithReplyKeyboard(chatId, "Название изменено.", listKeyboard());
        refreshAll(entry.kind());
    }

    private void handleCallback(TelegramApi.Incoming update) throws IOException, InterruptedException {
        api.answerCallback(update.callbackId());

        String data = update.callbackData() == null ? "" : update.callbackData();
        String[] parts = data.split(":");
        if (parts.length == 0) {
            return;
        }

        switch (parts[0]) {
            case "newp" -> addWithPriority(update, parts);
            case "done" -> deleteEntry(update, parts[1]);
            case "delete" -> askDeleteConfirmation(update, parts[1]);
            case "confirm" -> confirmDelete(update, parts[1]);
            case "canceldelete" -> pendingDeletions.remove(update.userId(), parseId(parts[1]));
            case "edit" -> startEditing(update, parts[1]);
            case "priority" -> changePriority(update, parts);
            default -> log.debug("Неизвестное действие Telegram: {}", data);
        }
    }

    private void addWithPriority(TelegramApi.Incoming update, String[] parts)
            throws IOException, InterruptedException {
        Pending pending = pendingActions.get(update.userId());
        if (pending == null || pending.action() != Action.ADD_PRIORITY || parts.length != 2) {
            return;
        }

        Priority priority = Priority.fromCode(Integer.parseInt(parts[1]));
        store.add(pending.kind(), pending.title(), priority, update.userId());
        pendingActions.remove(update.userId());
        selectedLists.put(update.userId(), pending.kind());

        api.sendMessageWithReplyKeyboard(
                update.chatId(),
                "Добавлено: " + priority.mark() + " " + pending.title(),
                listKeyboard());
        refreshAll(pending.kind());
    }

    private void deleteEntry(TelegramApi.Incoming update, String rawId)
            throws IOException, InterruptedException {
        long id = parseId(rawId);
        Entry entry = store.find(id);
        if (entry == null) {
            return;
        }

        store.delete(id);
        api.sendMessageWithReplyKeyboard(update.chatId(), "Запись удалена.", keyboardFor(update.userId()));
        refreshAll(entry.kind());
    }

    private void askDeleteConfirmation(TelegramApi.Incoming update, String rawId)
            throws IOException, InterruptedException {
        long id = parseId(rawId);
        Entry entry = store.find(id);
        if (entry == null) {
            return;
        }

        pendingDeletions.put(update.userId(), id);
        api.sendMessage(
                update.chatId(),
                "Удалить «" + entry.title() + "»?",
                List.of(List.of(
                        new TelegramApi.Button("Да, удалить", "confirm:" + id),
                        new TelegramApi.Button("Отмена", "canceldelete:" + id))));
    }

    private void confirmDelete(TelegramApi.Incoming update, String rawId)
            throws IOException, InterruptedException {
        long id = parseId(rawId);
        if (!pendingDeletions.remove(update.userId(), id)) {
            return;
        }

        Entry entry = store.find(id);
        if (entry == null) {
            return;
        }

        store.delete(id);
        api.sendMessageWithReplyKeyboard(update.chatId(), "Запись удалена.", keyboardFor(update.userId()));
        refreshAll(entry.kind());
    }

    private void startEditing(TelegramApi.Incoming update, String rawId)
            throws IOException, InterruptedException {
        long id = parseId(rawId);
        Entry entry = store.find(id);
        if (entry == null) {
            return;
        }

        pendingActions.put(update.userId(), new Pending(Action.EDIT_TITLE, entry.kind(), id, null));
        selectedLists.put(update.userId(), entry.kind());
        api.sendMessageWithReplyKeyboard(
                update.chatId(),
                "Введите новое название для «" + entry.title() + "». Для отмены нажмите «К спискам» или отправьте /cancel.",
                listKeyboard());
    }

    private void changePriority(TelegramApi.Incoming update, String[] parts) throws IOException, InterruptedException {
        if (parts.length != 3) {
            return;
        }

        long id = parseId(parts[1]);
        Entry entry = store.find(id);
        if (entry == null) {
            return;
        }

        store.updatePriority(id, Priority.fromCode(Integer.parseInt(parts[2])));
        refreshAll(entry.kind());
    }

    private void ensureListMessage(long chatId, Kind kind) throws IOException, InterruptedException {
        ListMessage existing = store.listMessages(kind).stream()
                .filter(message -> message.chatId() == chatId)
                .findFirst()
                .orElse(null);

        if (existing == null) {
            int messageId = api.sendMessage(chatId, render(kind), inlineKeyboard(kind));
            store.saveListMessage(chatId, kind, messageId);
            return;
        }

        try {
            api.editMessage(chatId, existing.messageId(), render(kind), inlineKeyboard(kind));
        } catch (IOException e) {
            if (!isUnavailableMessageError(e)) {
                throw e;
            }

            log.info("Сообщение списка {} в чате {} недоступно. Создаю новое.", kind, chatId);
            int messageId = api.sendMessage(chatId, render(kind), inlineKeyboard(kind));
            store.saveListMessage(chatId, kind, messageId);
        }
    }

    private void refreshAll(Kind kind) throws IOException, InterruptedException {
        String text = render(kind);
        List<List<TelegramApi.Button>> keyboard = inlineKeyboard(kind);

        for (ListMessage message : store.listMessages(kind)) {
            try {
                api.editMessage(message.chatId(), message.messageId(), text, keyboard);
            } catch (IOException e) {
                if (!isUnavailableMessageError(e)) {
                    throw e;
                }

                log.info("Сообщение списка {} в чате {} недоступно. Создаю новое.", kind, message.chatId());
                int newMessageId = api.sendMessage(message.chatId(), text, keyboard);
                store.saveListMessage(message.chatId(), kind, newMessageId);
            }
        }
    }

    private boolean isUnavailableMessageError(IOException exception) {
        String message = exception.getMessage();
        return message != null && (
                message.contains("message to edit not found")
                        || message.contains("message can't be edited")
                        || message.contains("message identifier is not specified"));
    }

    private String render(Kind kind) {
        List<Entry> entries = store.open(kind);
        StringBuilder text = new StringBuilder(kind == Kind.BUY ? "🛒 Покупки" : "📋 Дела");

        if (entries.isEmpty()) {
            text.append("\n\nПока пусто. Нажмите «➕ Добавить» в клавиатуре.");
            return text.toString();
        }

        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            text.append("\n").append(i + 1)
                    .append(". ").append(entry.priority().mark())
                    .append(" ").append(entry.title());
        }
        return text.toString();
    }

    private List<List<TelegramApi.Button>> inlineKeyboard(Kind kind) {
        List<List<TelegramApi.Button>> rows = new ArrayList<>();

        for (Entry entry : store.open(kind)) {
            rows.add(List.of(
                    new TelegramApi.Button("✓", "done:" + entry.id()),
                    new TelegramApi.Button("✏️", "edit:" + entry.id()),
                    new TelegramApi.Button("🗑", "delete:" + entry.id())));
            rows.add(List.of(
                    new TelegramApi.Button("🔴", "priority:" + entry.id() + ":1"),
                    new TelegramApi.Button("🟡", "priority:" + entry.id() + ":2"),
                    new TelegramApi.Button("🟢", "priority:" + entry.id() + ":3")));
        }
        return rows;
    }

    private List<List<TelegramApi.Button>> priorityKeyboard(String prefix) {
        return List.of(List.of(
                new TelegramApi.Button("🔴 Высокий", prefix + "1"),
                new TelegramApi.Button("🟡 Обычный", prefix + "2"),
                new TelegramApi.Button("🟢 Низкий", prefix + "3")));
    }

    private List<List<String>> keyboardFor(long userId) {
        return selectedLists.containsKey(userId) ? listKeyboard() : mainKeyboard();
    }

    private List<List<String>> mainKeyboard() {
        return List.of(List.of(BUY_BUTTON), List.of(PLAN_BUTTON));
    }

    private List<List<String>> listKeyboard() {
        return List.of(List.of(ADD_BUTTON), List.of(BACK_BUTTON));
    }

    private String firstWord(String text) {
        int separator = text.indexOf(' ');
        return separator < 0 ? text : text.substring(0, separator);
    }

    private boolean isCommand(String value, String command) {
        return value.equals(command) || value.startsWith(command + "@");
    }

    private boolean isValidTitle(String title) {
        return title != null && !title.isBlank() && title.length() <= MAX_TITLE;
    }

    private long parseId(String value) {
        return Long.parseLong(value);
    }

    private enum Action {
        ADD_TITLE,
        ADD_PRIORITY,
        EDIT_TITLE
    }

    private record Pending(Action action, Kind kind, Long entryId, String title) {
    }
}
