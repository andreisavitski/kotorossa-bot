package kotorossa;

public enum Kind {

    BUY("buy"),

    PLAN("plan");

    private final String db;

    Kind(String db) {
        this.db = db;
    }

    public String db() {
        return db;
    }

    public static Kind fromDb(String value) {
        for (Kind kind : values()) {
            if (kind.db.equals(value)) {
                return kind;
            }
        }
        throw new IllegalArgumentException("Неизвестный тип записи: " + value);
    }
}
