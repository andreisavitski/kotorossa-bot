package kotorossa;

import java.util.List;

public final class Handler {

    private static final int MAX_TITLE = 500;

    private final EntryStore store;

    private final java.util.Set<Long> allowed;

    private final java.util.Map<Long, Step> steps = new java.util.HashMap<>();

    public Handler(EntryStore store, java.util.Set<Long> allowed) {
        this.store = store;
        this.allowed = java.util.Set.copyOf(allowed);
    }

    public Reply onText(long userId, String raw) {
        if (!allowed.contains(userId)) {
            return Reply.text(Phrases.FORBIDDEN);
        }
        String text = raw == null ? "" : raw.trim();
        if (text.isEmpty() || text.equals("/start") || text.equals("/help")) {
            steps.remove(userId);
            return menu();
        }

        Shortcut shortcut = Shortcut.parse(text);
        if (shortcut != null) {
            if (shortcut.title == null) {
                return new Reply("Напишите текст после команды. Например: /buy молоко", keyboardFor(userId));
            }
            String tooLong = tooLong(shortcut.title);
            if (tooLong != null) {
                return new Reply(tooLong, keyboardFor(userId));
            }
            return addAndShow(userId, shortcut.kind, shortcut.title, shortcut.priority);
        }

        if (text.equals(Phrases.BUY)) {
            return showList(userId, Kind.BUY);
        }
        if (text.equals(Phrases.PLANS)) {
            return showList(userId, Kind.PLAN);
        }
        if (text.equals(Phrases.BACK)) {
            return back(userId);
        }

        Step step = steps.getOrDefault(userId, Step.menu());
        return switch (step.phase) {
            case MENU -> menu();
            case LIST -> onList(userId, step.kind, text);
            case TITLE -> onTitle(userId, step.kind, text);
            case PRIORITY -> onPriority(userId, step, text);
            case DONE_ID -> onDone(userId, step.kind, text);
        };
    }

    private Reply onList(long userId, Kind kind, String text) {
        if (text.equals(Phrases.ADD)) {
            steps.put(userId, Step.title(kind));
            return new Reply("Что добавить в «" + Phrases.listTitle(kind) + "»?", List.of(List.of(Phrases.BACK)));
        }
        if (text.equals(Phrases.doneButton(kind))) {
            if (store.open(kind).isEmpty()) {
                return showList(userId, kind);
            }
            steps.put(userId, Step.done(kind));
            return new Reply(format(kind, store.open(kind)) + "\n\nНапишите номер строки.", Phrases.listKeys(kind));
        }
        return new Reply("Нажмите кнопку внизу или пришлите /buy текст.", Phrases.listKeys(kind));
    }

    private Reply onTitle(long userId, Kind kind, String text) {
        String tooLong = tooLong(text);
        if (tooLong != null) {
            return new Reply(tooLong, List.of(List.of(Phrases.BACK)));
        }
        steps.put(userId, Step.priority(kind, text));
        return new Reply("Какой приоритет у «" + text + "»?", Phrases.priorityKeys());
    }

    private Reply onPriority(long userId, Step step, String text) {
        Priority priority = Priority.fromText(text);
        if (priority == null) {
            return new Reply("Выберите приоритет кнопкой.", Phrases.priorityKeys());
        }
        return addAndShow(userId, step.kind, step.title, priority);
    }

    private Reply onDone(long userId, Kind kind, String text) {
        if (text.equals(Phrases.ADD) || text.equals(Phrases.doneButton(kind))) {
            return onList(userId, kind, text);
        }
        List<Entry> open = store.open(kind);
        int number;
        try {
            number = Integer.parseInt(text);
        } catch (NumberFormatException e) {
            return new Reply("Нужен номер строки, например 1.", Phrases.listKeys(kind));
        }
        if (number < 1 || number > open.size()) {
            return new Reply("Такого номера нет. Сейчас строк: " + open.size() + ".", Phrases.listKeys(kind));
        }
        Entry entry = open.get(number - 1);
        store.markDone(entry.id(), kind);
        steps.put(userId, Step.list(kind));
        String header = "Готово: " + entry.priority().mark() + " " + entry.title();
        return new Reply(header + "\n\n" + format(kind, store.open(kind)), Phrases.listKeys(kind));
    }

    private Reply addAndShow(long userId, Kind kind, String title, Priority priority) {
        store.add(kind, title, priority, userId);
        steps.put(userId, Step.list(kind));
        String header = "Добавлено в «" + Phrases.listTitle(kind) + "»: " + priority.mark() + " " + title;
        return new Reply(header + "\n\n" + format(kind, store.open(kind)), Phrases.listKeys(kind));
    }

    private Reply showList(long userId, Kind kind) {
        steps.put(userId, Step.list(kind));
        return new Reply(format(kind, store.open(kind)), Phrases.listKeys(kind));
    }

    private Reply back(long userId) {
        Step step = steps.getOrDefault(userId, Step.menu());
        if (step.phase == Step.Phase.LIST || step.phase == Step.Phase.MENU || step.kind == null) {
            steps.remove(userId);
            return menu();
        }
        return showList(userId, step.kind);
    }

    private Reply menu() {
        return new Reply(Phrases.HELP, Phrases.menuKeys());
    }

    private List<List<String>> keyboardFor(long userId) {
        Step step = steps.get(userId);
        if (step == null || step.kind == null || step.phase == Step.Phase.MENU) {
            return Phrases.menuKeys();
        }
        if (step.phase == Step.Phase.PRIORITY) {
            return Phrases.priorityKeys();
        }
        return Phrases.listKeys(step.kind);
    }

    static String format(Kind kind, List<Entry> items) {
        if (items.isEmpty()) {
            return Phrases.listTitle(kind) + "\n\nПока пусто. Нажмите «Добавить».";
        }
        StringBuilder builder = new StringBuilder(Phrases.listTitle(kind));
        int number = 1;
        for (Entry entry : items) {
            builder.append('\n')
                    .append(number++)
                    .append(". ")
                    .append(entry.priority().mark())
                    .append(' ')
                    .append(entry.title());
        }
        return builder.toString();
    }

    private static String tooLong(String title) {
        if (title.length() > MAX_TITLE) {
            return "Слишком длинно. До " + MAX_TITLE + " символов.";
        }
        return null;
    }

    private static final class Step {
        enum Phase {MENU, LIST, TITLE, PRIORITY, DONE_ID}

        final Phase phase;
        final Kind kind;
        final String title;

        private Step(Phase phase, Kind kind, String title) {
            this.phase = phase;
            this.kind = kind;
            this.title = title;
        }

        static Step menu() {
            return new Step(Phase.MENU, null, null);
        }

        static Step list(Kind kind) {
            return new Step(Phase.LIST, kind, null);
        }

        static Step title(Kind kind) {
            return new Step(Phase.TITLE, kind, null);
        }

        static Step priority(Kind kind, String title) {
            return new Step(Phase.PRIORITY, kind, title);
        }

        static Step done(Kind kind) {
            return new Step(Phase.DONE_ID, kind, null);
        }
    }
}
