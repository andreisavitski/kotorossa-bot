package kotorossa;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public record Config(String token, Set<Long> allowedUserIds, Path databasePath) {
    private static final Path DEFAULT_DATABASE_PATH = Path.of("data", "kotorossa.db");

    public static Config load() throws IOException {
        Path envPath = Path.of(".env");
        Map<String, String> fileValues = Files.exists(envPath) ? parseEnv(Files.readString(envPath)) : Map.of();
        String token = value("BOT_TOKEN", fileValues);
        String ids = value("ALLOWED_USER_IDS", fileValues);
        String configuredPath = value("DATABASE_PATH", fileValues);
        if (token == null || token.isBlank()) throw new IllegalStateException("Не задан BOT_TOKEN. Укажите его в .env или переменных окружения.");
        if (ids == null || ids.isBlank()) throw new IllegalStateException("Не задан ALLOWED_USER_IDS. Укажите Telegram ID через запятую.");

        Set<Long> allowedIds;
        try {
            allowedIds = Arrays.stream(ids.split(",")).map(String::trim).filter(s -> !s.isEmpty())
                    .map(Long::parseLong).collect(Collectors.toUnmodifiableSet());
        } catch (NumberFormatException e) {
            throw new IllegalStateException("ALLOWED_USER_IDS должен содержать только числовые Telegram ID.", e);
        }
        if (allowedIds.isEmpty()) throw new IllegalStateException("ALLOWED_USER_IDS пуст.");
        Path databasePath = configuredPath == null || configuredPath.isBlank() ? DEFAULT_DATABASE_PATH : Path.of(configuredPath.trim());
        return new Config(token.trim(), allowedIds, databasePath.toAbsolutePath().normalize());
    }

    private static String value(String key, Map<String, String> fileValues) {
        String environmentValue = System.getenv(key);
        return environmentValue != null && !environmentValue.isBlank() ? environmentValue : fileValues.get(key);
    }

    static Map<String, String> parseEnv(String text) {
        Map<String, String> values = new LinkedHashMap<>();
        for (String line : text.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
            if (trimmed.startsWith("export ")) trimmed = trimmed.substring(7).trim();
            int separator = trimmed.indexOf('=');
            if (separator < 1) continue;
            String key = trimmed.substring(0, separator).trim();
            String value = trimmed.substring(separator + 1).trim();
            if (value.length() >= 2 && ((value.startsWith("\"") && value.endsWith("\"")) || (value.startsWith("'") && value.endsWith("'")))) value = value.substring(1, value.length() - 1);
            values.put(key, value);
        }
        return values;
    }
}
