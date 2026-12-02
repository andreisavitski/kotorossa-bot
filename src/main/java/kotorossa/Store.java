package kotorossa;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

public final class Store implements EntryStore, AutoCloseable {

    private final DbTarget target;

    private Connection connection;

    private Store(DbTarget target) {
        this.target = target;
    }

    public static Store open(DbTarget target) throws SQLException, IOException {
        Store store = new Store(target);
        store.connect();
        store.migrate();
        return store;
    }

    @Override
    public synchronized Entry add(Kind kind, String title, Priority priority, long authorId) {
        String sql = "INSERT INTO entries (kind, title, priority, author_id) VALUES (?, ?, ?, ?) RETURNING id";
        try {
            ensure();
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setString(1, kind.db());
                statement.setString(2, title);
                statement.setInt(3, priority.code());
                statement.setLong(4, authorId);
                try (ResultSet rows = statement.executeQuery()) {
                    rows.next();
                    return new Entry(rows.getLong(1), kind, title, priority, authorId);
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось сохранить запись", e);
        }
    }

    @Override
    public synchronized List<Entry> open(Kind kind) {
        String sql = """
                SELECT id, kind, title, priority, author_id
                FROM entries
                WHERE kind = ? AND done = FALSE
                ORDER BY priority, id
                """;
        try {
            ensure();
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setString(1, kind.db());
                try (ResultSet rows = statement.executeQuery()) {
                    List<Entry> items = new ArrayList<>();
                    while (rows.next()) {
                        items.add(new Entry(
                                rows.getLong("id"),
                                Kind.fromDb(rows.getString("kind")),
                                rows.getString("title"),
                                Priority.fromCode(rows.getInt("priority")),
                                rows.getLong("author_id")));
                    }
                    return items;
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось прочитать список", e);
        }
    }

    @Override
    public synchronized void markDone(long id, Kind kind) {
        String sql = "UPDATE entries SET done = TRUE, done_at = NOW() WHERE id = ? AND kind = ? AND done = FALSE";
        try {
            ensure();
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setLong(1, id);
                statement.setString(2, kind.db());
                statement.executeUpdate();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось отметить запись", e);
        }
    }

    @Override
    public synchronized void close() {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException ignored) {
                connection = null;
            }
        }
    }

    private void connect() throws SQLException {
        Properties properties = new Properties();
        properties.setProperty("user", target.user());
        properties.setProperty("password", target.password());
        properties.setProperty("connectTimeout", "10");
        properties.setProperty("socketTimeout", "30");
        connection = DriverManager.getConnection(target.jdbcUrl(), properties);
    }

    private void ensure() throws SQLException {
        if (connection == null || connection.isClosed() || !connection.isValid(2)) {
            connect();
        }
    }

    private void migrate() throws SQLException, IOException {
        String sql;
        try (InputStream input = Store.class.getResourceAsStream("/schema.sql")) {
            if (input == null) {
                throw new IllegalStateException("Нет schema.sql в ресурсах.");
            }
            sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        for (String part : sql.split(";")) {
            String statementText = part.trim();
            if (statementText.isEmpty()) {
                continue;
            }
            try (Statement statement = connection.createStatement()) {
                statement.execute(statementText);
            }
        }
    }
}
