package kotorossa;

public enum Priority {
    HIGH(1, "🔴"),
    NORMAL(2, "🟡"),
    LOW(3, "🟢");

    private final int code;
    private final String mark;

    Priority(int code, String mark) {
        this.code = code;
        this.mark = mark;
    }

    public int code() {
        return code;
    }

    public String mark() {
        return mark;
    }

    public static Priority fromCode(int code) {
        for (Priority value : values()) if (value.code == code) return value;
        throw new IllegalArgumentException("Неизвестный приоритет: " + code);
    }

    public static Priority fromText(String text) {
        if (text == null) return null;
        return switch (text.trim().toLowerCase()) {
            case "высокий", "🔴 высокий" -> HIGH;
            case "обычный", "🟡 обычный" -> NORMAL;
            case "низкий", "🟢 низкий" -> LOW;
            default -> null;
        };
    }
}
