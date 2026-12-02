package kotorossa;

import java.util.List;

public final class Phrases {

    public static final String BUY = "🛒 Покупки";

    public static final String PLANS = "📋 Дела";

    public static final String ADD = "➕ Добавить";

    public static final String BOUGHT = "✅ Купили";

    public static final String DID = "✅ Сделали";

    public static final String BACK = "⬅️ Назад";

    public static final String HIGH = "🔴 Высокий";

    public static final String NORMAL = "🟡 Обычный";

    public static final String LOW = "🟢 Низкий";

    public static final String FORBIDDEN = "Этот бот только для нашей семьи.";

    public static final String HELP = """
            Это наши покупки и дела.
            
            🛒 Покупки и 📋 Дела — открыть список.
            ➕ Добавить — новая строка, потом приоритет.
            ✅ Купили или ✅ Сделали — затем номер строки.
            
            Быстро, без кнопок:
            /buy молоко
            /buy ! молоко — высокий приоритет
            /plan ~ позвонить — низкий приоритет
            """;

    private Phrases() {
    }

    public static List<List<String>> menuKeys() {
        return List.of(List.of(BUY, PLANS));
    }

    public static List<List<String>> listKeys(Kind kind) {
        String done = kind == Kind.BUY ? BOUGHT : DID;
        return List.of(List.of(ADD, done), List.of(BACK));
    }

    public static List<List<String>> priorityKeys() {
        return List.of(List.of(HIGH, NORMAL, LOW), List.of(BACK));
    }

    public static String listTitle(Kind kind) {
        return kind == Kind.BUY ? "Покупки" : "Дела";
    }

    public static String doneButton(Kind kind) {
        return kind == Kind.BUY ? BOUGHT : DID;
    }
}
