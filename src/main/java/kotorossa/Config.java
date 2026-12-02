package kotorossa;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public record Config(String token, Set<Long> allowedUserIds, DbTarget database) {

    public static Config load() throws IOException {
        Map<String, String> file = Map.of();
        Path envFile = Path.of(".env");
        if (Files.exists(envFile)) {
            file = parseEnv(Files.readString(envFile));
        }
        String token = value("BOT_TOKEN", file);
        String ids = value("ALLOWED_USER_IDS", file);
        String databaseUrl = value("DATABASE_URL", file);
        if (token == null || token.isBlank()) {
            throw new IllegalStateException("Нет BOT_TOKEN. Скопируйте .env.example в .env и заполните его.");
        }
        if (ids == null || ids.isBlank()) {
            throw new IllegalStateException("Нет ALLOWED_USER_IDS. Укажите telegram id через запятую.");
        }
        if (databaseUrl == null || databaseUrl.isBlank()) {
            throw new IllegalStateException("Нет DATABASE_URL. Нужен адрес Postgres, локальный или Neon.");
        }
        Set<Long> allowed = java.util.Arrays.stream(ids.split(","))
                .map(String::trim)
                .filter(part -> !part.isEmpty())
                .map(Long::valueOf)
                .collect(Collectors.toUnmodifiableSet());
        if (allowed.isEmpty()) {
            throw new IllegalStateException("ALLOWED_USER_IDS пуст.");
        }
        return new Config(token.trim(), allowed, parseDatabaseUrl(databaseUrl.trim()));
    }

    static String value(String key, Map<String, String> file) {
        String fromEnv = System.getenv(key);
        if (fromEnv != null && !fromEnv.isBlank()) {
            return fromEnv;
        }
        return file.get(key);
    }

    static Map<String, String> parseEnv(String text) {
        Map<String, String> map = new LinkedHashMap<>();
        for (String line : text.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            if (trimmed.startsWith("export ")) {
                trimmed = trimmed.substring("export ".length()).trim();
            }
            int eq = trimmed.indexOf('=');
            if (eq < 1) {
                continue;
            }
            String key = trimmed.substring(0, eq).trim();
            String value = trimmed.substring(eq + 1).trim();
            if (value.length() >= 2 && ((value.startsWith("\"") && value.endsWith("\""))
                    || (value.startsWith("'") && value.endsWith("'")))) {
                value = value.substring(1, value.length() - 1);
            }
            map.put(key, value);
        }
        return map;
    }

    static DbTarget parseDatabaseUrl(String url) {
        if (url.startsWith("jdbc:postgresql:")) {
            return parseJdbc(url);
        }
        String normalized = url;
        if (normalized.startsWith("postgres://")) {
            normalized = "postgresql://" + normalized.substring("postgres://".length());
        }
        if (!normalized.startsWith("postgresql://")) {
            throw new IllegalArgumentException("DATABASE_URL должен начинаться с postgresql:// или jdbc:postgresql:");
        }
        URI uri = URI.create(normalized);
        String userInfo = uri.getRawUserInfo();
        if (userInfo == null || !userInfo.contains(":")) {
            throw new IllegalArgumentException("В DATABASE_URL нужны пользователь и пароль: postgresql://user:password@host/db");
        }
        int colon = userInfo.indexOf(':');
        String user = decode(userInfo.substring(0, colon));
        String password = decode(userInfo.substring(colon + 1));
        String path = uri.getPath();
        if (path == null || path.length() < 2) {
            throw new IllegalArgumentException("В DATABASE_URL нет имени базы.");
        }
        StringBuilder jdbc = new StringBuilder("jdbc:postgresql://").append(uri.getHost());
        if (uri.getPort() > 0) {
            jdbc.append(':').append(uri.getPort());
        }
        jdbc.append(path);
        if (uri.getRawQuery() != null && !uri.getRawQuery().isEmpty()) {
            jdbc.append('?').append(uri.getRawQuery());
        }
        return new DbTarget(jdbc.toString(), user, password);
    }

    private static DbTarget parseJdbc(String url) {
        int queryStart = url.indexOf('?');
        String base = queryStart < 0 ? url : url.substring(0, queryStart);
        String query = queryStart < 0 ? "" : url.substring(queryStart + 1);
        String user = null;
        String password = null;
        StringBuilder kept = new StringBuilder();
        if (!query.isEmpty()) {
            for (String part : query.split("&")) {
                int eq = part.indexOf('=');
                String key = eq < 0 ? part : part.substring(0, eq);
                String value = eq < 0 ? "" : decode(part.substring(eq + 1));
                if (key.equals("user")) {
                    user = value;
                } else if (key.equals("password")) {
                    password = value;
                } else {
                    if (!kept.isEmpty()) {
                        kept.append('&');
                    }
                    kept.append(part);
                }
            }
        }
        if (user == null || password == null) {
            throw new IllegalArgumentException("В JDBC-адресе нужны user и password, либо используйте postgresql://user:password@host/db");
        }
        String jdbc = kept.isEmpty() ? base : base + "?" + kept;
        return new DbTarget(jdbc, user, password);
    }

    private static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }
}
