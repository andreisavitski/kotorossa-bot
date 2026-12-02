package kotorossa;

import java.util.List;

public record Reply(String text, List<List<String>> keyboard) {

    public Reply {
        keyboard = keyboard == null ? List.of() : List.copyOf(keyboard);
    }

    public static Reply text(String text) {
        return new Reply(text, List.of());
    }
}
