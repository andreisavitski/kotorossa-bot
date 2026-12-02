package kotorossa;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;

public final class Store implements AutoCloseable {
    private final HikariDataSource dataSource;

    private Store(HikariDataSource dataSource) {
        this.dataSource = dataSource;
    }

    public static Store open(Config config) {
        HikariConfig pool = new HikariConfig();
        pool.setJdbcUrl(config.jdbcUrl());
        pool.setUsername(config.databaseUser());
        pool.setPassword(config.databasePassword());
        pool.setMaximumPoolSize(5);
        pool.setMinimumIdle(1);
        pool.setConnectionTimeout(10_000);
        pool.setPoolName("kotorossa-db");
        HikariDataSource dataSource = new HikariDataSource(pool);
        try {
            Flyway.configure().dataSource(dataSource).locations("classpath:db/migration")
                    .baselineOnMigrate(true).baselineVersion("1").load().migrate();
            return new Store(dataSource);
        } catch (RuntimeException e) {
            dataSource.close();
            throw e;
        }
    }

    public Entry add(Kind kind, String title, Priority priority, long authorId) {
        String sql = "INSERT INTO entries (kind, title, priority, author_id) VALUES (?, ?, ?, ?) RETURNING id";
        try (Connection c = dataSource.getConnection(); PreparedStatement s = c.prepareStatement(sql)) {
            s.setString(1, kind.db()); s.setString(2, title); s.setInt(3, priority.code()); s.setLong(4, authorId);
            try (ResultSet r = s.executeQuery()) {
                r.next();
                return new Entry(r.getLong(1), kind, title, priority, authorId);
            }
        } catch (SQLException e) { throw new IllegalStateException("Не удалось добавить запись", e); }
    }

    public List<Entry> open(Kind kind) {
        String sql = "SELECT id, kind, title, priority, author_id FROM entries WHERE kind = ? AND done = FALSE ORDER BY priority, id";
        try (Connection c = dataSource.getConnection(); PreparedStatement s = c.prepareStatement(sql)) {
            s.setString(1, kind.db());
            try (ResultSet r = s.executeQuery()) {
                List<Entry> result = new ArrayList<>();
                while (r.next()) result.add(readEntry(r));
                return result;
            }
        } catch (SQLException e) { throw new IllegalStateException("Не удалось прочитать список", e); }
    }

    public Entry find(long id) {
        try (Connection c = dataSource.getConnection();
             PreparedStatement s = c.prepareStatement("SELECT id, kind, title, priority, author_id FROM entries WHERE id = ? AND done = FALSE")) {
            s.setLong(1, id);
            try (ResultSet r = s.executeQuery()) { return r.next() ? readEntry(r) : null; }
        } catch (SQLException e) { throw new IllegalStateException("Не удалось найти запись", e); }
    }

    public void update(long id, String title, Priority priority) {
        try (Connection c = dataSource.getConnection();
             PreparedStatement s = c.prepareStatement("UPDATE entries SET title = ?, priority = ? WHERE id = ? AND done = FALSE")) {
            s.setString(1, title); s.setInt(2, priority.code()); s.setLong(3, id); s.executeUpdate();
        } catch (SQLException e) { throw new IllegalStateException("Не удалось изменить запись", e); }
    }

    public void updatePriority(long id, Priority priority) {
        try (Connection c = dataSource.getConnection();
             PreparedStatement s = c.prepareStatement("UPDATE entries SET priority = ? WHERE id = ? AND done = FALSE")) {
            s.setInt(1, priority.code()); s.setLong(2, id); s.executeUpdate();
        } catch (SQLException e) { throw new IllegalStateException("Не удалось изменить приоритет", e); }
    }

    public void delete(long id) {
        try (Connection c = dataSource.getConnection();
             PreparedStatement s = c.prepareStatement("DELETE FROM entries WHERE id = ?")) {
            s.setLong(1, id); s.executeUpdate();
        } catch (SQLException e) { throw new IllegalStateException("Не удалось удалить запись", e); }
    }

    public List<ListMessage> listMessages(Kind kind) {
        String sql = "SELECT chat_id, kind, message_id FROM list_messages WHERE kind = ?";
        try (Connection c = dataSource.getConnection(); PreparedStatement s = c.prepareStatement(sql)) {
            s.setString(1, kind.db());
            try (ResultSet r = s.executeQuery()) {
                List<ListMessage> result = new ArrayList<>();
                while (r.next()) result.add(new ListMessage(r.getLong(1), Kind.fromDb(r.getString(2)), r.getInt(3)));
                return result;
            }
        } catch (SQLException e) { throw new IllegalStateException("Не удалось получить сообщения списков", e); }
    }

    public List<ListMessage> listMessages() {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement();
             ResultSet r = s.executeQuery("SELECT chat_id, kind, message_id FROM list_messages")) {
            List<ListMessage> result = new ArrayList<>();
            while (r.next()) result.add(new ListMessage(r.getLong(1), Kind.fromDb(r.getString(2)), r.getInt(3)));
            return result;
        } catch (SQLException e) { throw new IllegalStateException("Не удалось получить зарегистрированные чаты", e); }
    }

    public void saveListMessage(long chatId, Kind kind, int messageId) {
        String sql = "INSERT INTO list_messages (chat_id, kind, message_id) VALUES (?, ?, ?) " +
                "ON CONFLICT (chat_id, kind) DO UPDATE SET message_id = EXCLUDED.message_id, updated_at = NOW()";
        try (Connection c = dataSource.getConnection(); PreparedStatement s = c.prepareStatement(sql)) {
            s.setLong(1, chatId); s.setString(2, kind.db()); s.setInt(3, messageId); s.executeUpdate();
        } catch (SQLException e) { throw new IllegalStateException("Не удалось сохранить сообщение списка", e); }
    }

    private Entry readEntry(ResultSet r) throws SQLException {
        return new Entry(r.getLong("id"), Kind.fromDb(r.getString("kind")), r.getString("title"),
                Priority.fromCode(r.getInt("priority")), r.getLong("author_id"));
    }

    @Override public void close() { dataSource.close(); }
}
