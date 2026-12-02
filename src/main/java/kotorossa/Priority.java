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
        for (Priority priority : values()) {
            if (priority.code == code) {
                return priority;
            }
        }
        throw new IllegalArgumentException("Неизвестный приоритет: " + code);
    }

    public static Priority fromText(String text) {
        if (text == null) {
            return null;
        }
        String value = text.trim().toLowerCase();
        if (value.equals(Phrases.HIGH.toLowerCase()) || value.equals("высокий")) {
            return HIGH;
        }
        if (value.equals(Phrases.NORMAL.toLowerCase()) || value.equals("обычный")) {
            return NORMAL;
        }
        if (value.equals(Phrases.LOW.toLowerCase()) || value.equals("низкий")) {
            return LOW;
        }
        return null;
    }
}
