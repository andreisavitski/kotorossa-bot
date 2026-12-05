package kotorossa;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;

public final class Store implements AutoCloseable {
    private final Connection connection;
    private Store(Connection connection) { this.connection = connection; }

    public static Store open(Config config) throws IOException, SQLException {
        Files.createDirectories(config.databasePath().getParent());
        Connection connection = DriverManager.getConnection("jdbc:sqlite:" + config.databasePath());
        try {
            try (Statement s = connection.createStatement()) {
                s.execute("PRAGMA busy_timeout = 5000");
                s.execute("PRAGMA foreign_keys = ON");
                s.execute("PRAGMA journal_mode = WAL");
                s.execute("PRAGMA synchronous = NORMAL");
            }
            initializeSchema(connection);
            return new Store(connection);
        } catch (SQLException | IOException e) {
            try { connection.close(); } catch (SQLException closeError) { e.addSuppressed(closeError); }
            throw e;
        }
    }

    private static void initializeSchema(Connection connection) throws IOException, SQLException {
        try (InputStream input = Store.class.getResourceAsStream("/schema.sql")) {
            if (input == null) throw new IllegalStateException("Не найден schema.sql в ресурсах приложения.");
            String schema = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            try (Statement s = connection.createStatement()) {
                for (String sql : schema.split(";")) if (!sql.isBlank()) s.execute(sql.trim());
            }
        }
    }

    public synchronized Entry add(Kind kind, String title, Priority priority, long authorId) {
        String sql = "INSERT INTO entries (kind, title, priority, author_id) VALUES (?, ?, ?, ?) RETURNING id";
        try (PreparedStatement s = connection.prepareStatement(sql)) {
            s.setString(1, kind.db()); s.setString(2, title); s.setInt(3, priority.code()); s.setLong(4, authorId);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) throw new SQLException("SQLite не вернул ID созданной записи.");
                return new Entry(r.getLong("id"), kind, title, priority, authorId);
            }
        } catch (SQLException e) { throw new IllegalStateException("Не удалось добавить запись", e); }
    }

    public synchronized List<Entry> open(Kind kind) {
        String sql = "SELECT id, kind, title, priority, author_id FROM entries WHERE kind = ? AND done = 0 ORDER BY priority, id";
        try (PreparedStatement s = connection.prepareStatement(sql)) {
            s.setString(1, kind.db());
            try (ResultSet r = s.executeQuery()) {
                List<Entry> result = new ArrayList<>(); while (r.next()) result.add(readEntry(r)); return result;
            }
        } catch (SQLException e) { throw new IllegalStateException("Не удалось прочитать список", e); }
    }

    public synchronized Entry find(long id) {
        try (PreparedStatement s = connection.prepareStatement("SELECT id, kind, title, priority, author_id FROM entries WHERE id = ? AND done = 0")) {
            s.setLong(1, id); try (ResultSet r = s.executeQuery()) { return r.next() ? readEntry(r) : null; }
        } catch (SQLException e) { throw new IllegalStateException("Не удалось найти запись", e); }
    }

    public synchronized void update(long id, String title, Priority priority) {
        try (PreparedStatement s = connection.prepareStatement("UPDATE entries SET title = ?, priority = ? WHERE id = ? AND done = 0")) {
            s.setString(1, title); s.setInt(2, priority.code()); s.setLong(3, id); s.executeUpdate();
        } catch (SQLException e) { throw new IllegalStateException("Не удалось изменить запись", e); }
    }

    public synchronized void updatePriority(long id, Priority priority) {
        try (PreparedStatement s = connection.prepareStatement("UPDATE entries SET priority = ? WHERE id = ? AND done = 0")) {
            s.setInt(1, priority.code()); s.setLong(2, id); s.executeUpdate();
        } catch (SQLException e) { throw new IllegalStateException("Не удалось изменить приоритет", e); }
    }

    public synchronized void delete(long id) {
        try (PreparedStatement s = connection.prepareStatement("DELETE FROM entries WHERE id = ?")) {
            s.setLong(1, id); s.executeUpdate();
        } catch (SQLException e) { throw new IllegalStateException("Не удалось удалить запись", e); }
    }

    public synchronized List<ListMessage> listMessages(Kind kind) {
        try (PreparedStatement s = connection.prepareStatement("SELECT chat_id, kind, message_id FROM list_messages WHERE kind = ?")) {
            s.setString(1, kind.db());
            try (ResultSet r = s.executeQuery()) {
                List<ListMessage> result = new ArrayList<>();
                while (r.next()) result.add(new ListMessage(r.getLong("chat_id"), Kind.fromDb(r.getString("kind")), r.getInt("message_id")));
                return result;
            }
        } catch (SQLException e) { throw new IllegalStateException("Не удалось получить сообщения списков", e); }
    }

    public synchronized void saveListMessage(long chatId, Kind kind, int messageId) {
        String sql = "INSERT INTO list_messages (chat_id, kind, message_id) VALUES (?, ?, ?) ON CONFLICT (chat_id, kind) DO UPDATE SET message_id = excluded.message_id, updated_at = CURRENT_TIMESTAMP";
        try (PreparedStatement s = connection.prepareStatement(sql)) {
            s.setLong(1, chatId); s.setString(2, kind.db()); s.setInt(3, messageId); s.executeUpdate();
        } catch (SQLException e) { throw new IllegalStateException("Не удалось сохранить сообщение списка", e); }
    }

    private Entry readEntry(ResultSet r) throws SQLException {
        return new Entry(r.getLong("id"), Kind.fromDb(r.getString("kind")), r.getString("title"), Priority.fromCode(r.getInt("priority")), r.getLong("author_id"));
    }
    @Override public synchronized void close() throws SQLException { connection.close(); }
}
