package kotorossa;

final class Shortcut {

    final Kind kind;

    final Priority priority;

    final String title;

    private Shortcut(Kind kind, Priority priority, String title) {
        this.kind = kind;
        this.priority = priority;
        this.title = title;
    }

    static Shortcut parse(String text) {
        if (text == null) {
            return null;
        }
        String value = text.trim();
        Kind kind = null;
        String rest = null;
        if (startsWithCommand(value, "/buy")) {
            kind = Kind.BUY;
            rest = value.substring("/buy".length()).trim();
        } else if (startsWithCommand(value, "/plan")) {
            kind = Kind.PLAN;
            rest = value.substring("/plan".length()).trim();
        }
        if (kind == null) {
            return null;
        }
        if (rest.startsWith("@")) {
            int space = rest.indexOf(' ');
            rest = space < 0 ? "" : rest.substring(space + 1).trim();
        }
        Priority priority = Priority.NORMAL;
        if (rest.startsWith("!")) {
            priority = Priority.HIGH;
            rest = rest.substring(1).trim();
        } else if (rest.startsWith("~")) {
            priority = Priority.LOW;
            rest = rest.substring(1).trim();
        }
        if (rest.isEmpty()) {
            return new Shortcut(kind, priority, null);
        }
        return new Shortcut(kind, priority, rest);
    }

    private static boolean startsWithCommand(String value, String command) {
        if (!value.startsWith(command)) {
            return false;
        }
        return value.length() == command.length()
                || value.charAt(command.length()) == ' '
                || value.charAt(command.length()) == '@';
    }
}
