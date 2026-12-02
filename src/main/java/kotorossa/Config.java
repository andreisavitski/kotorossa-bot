package kotorossa;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public record Config(String token, Set<Long> allowedUserIds, String jdbcUrl,
                     String databaseUser, String databasePassword) {

    public static Config load() throws IOException {
        Map<String, String> file = Files.exists(Path.of(".env"))
                ? parseEnv(Files.readString(Path.of(".env"))) : Map.of();

        String token = value("BOT_TOKEN", file);
        String ids = value("ALLOWED_USER_IDS", file);
        String jdbcUrl = value("JDBC_URL", file);
        String user = value("DB_USERNAME", file);
        String password = value("DB_PASSWORD", file);

        if (jdbcUrl == null || jdbcUrl.isBlank()) {
            String databaseUrl = value("DATABASE_URL", file);
            if (databaseUrl != null && !databaseUrl.isBlank()) {
                DbCredentials credentials = parseDatabaseUrl(databaseUrl.trim());
                jdbcUrl = credentials.jdbcUrl();
                user = credentials.user();
                password = credentials.password();
            }
        }

        if (token == null || token.isBlank()) {
            throw new IllegalStateException("Не задан BOT_TOKEN.");
        }
        if (ids == null || ids.isBlank()) {
            throw new IllegalStateException("Не задан ALLOWED_USER_IDS.");
        }
        if (jdbcUrl == null || !jdbcUrl.startsWith("jdbc:postgresql:")) {
            throw new IllegalStateException("Задайте JDBC_URL или DATABASE_URL для PostgreSQL.");
        }
        if (user == null || user.isBlank() || password == null) {
            throw new IllegalStateException("Задайте DB_USERNAME и DB_PASSWORD.");
        }

        Set<Long> allowed = Arrays.stream(ids.split(","))
                .map(String::trim)
                .filter(part -> !part.isEmpty())
                .map(Long::valueOf)
                .collect(Collectors.toUnmodifiableSet());
        if (allowed.isEmpty()) {
            throw new IllegalStateException("ALLOWED_USER_IDS пуст.");
        }
        return new Config(token.trim(), allowed, jdbcUrl.trim(), user.trim(), password);
    }

    private static String value(String key, Map<String, String> file) {
        String env = System.getenv(key);
        return env != null && !env.isBlank() ? env : file.get(key);
    }

    private static Map<String, String> parseEnv(String text) {
        Map<String, String> values = new LinkedHashMap<>();
        for (String line : text.split("\\R")) {
            String value = line.trim();
            if (value.isEmpty() || value.startsWith("#")) continue;
            if (value.startsWith("export ")) value = value.substring(7).trim();
            int separator = value.indexOf('=');
            if (separator < 1) continue;
            String key = value.substring(0, separator).trim();
            String content = value.substring(separator + 1).trim();
            if (content.length() >= 2 &&
                    ((content.startsWith("\"") && content.endsWith("\""))
                    || (content.startsWith("'") && content.endsWith("'")))) {
                content = content.substring(1, content.length() - 1);
            }
            values.put(key, content);
        }
        return values;
    }

    private static DbCredentials parseDatabaseUrl(String value) {
        String normalized = value.startsWith("postgres://")
                ? "postgresql://" + value.substring("postgres://".length()) : value;
        URI uri = URI.create(normalized);
        String userInfo = uri.getRawUserInfo();
        if (!normalized.startsWith("postgresql://") || userInfo == null || !userInfo.contains(":")) {
            throw new IllegalArgumentException("DATABASE_URL должен содержать postgresql://user:password@host/database");
        }
        int separator = userInfo.indexOf(':');
        String username = decode(userInfo.substring(0, separator));
        String password = decode(userInfo.substring(separator + 1));
        StringBuilder jdbc = new StringBuilder("jdbc:postgresql://").append(uri.getRawAuthority()
                .substring(userInfo.length() + 1)).append(uri.getRawPath());
        if (uri.getRawQuery() != null) jdbc.append('?').append(uri.getRawQuery());
        return new DbCredentials(jdbc.toString(), username, password);
    }

    private static String decode(String value) {
        return URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8);
    }

    private record DbCredentials(String jdbcUrl, String user, String password) {
    }
}
