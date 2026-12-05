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

    private Store(Connection connection) {
        this.connection = connection;
    }

    public static Store open(Config config) throws IOException, SQLException {
        Files.createDirectories(config.databasePath().getParent());
        Connection connection = DriverManager.getConnection("jdbc:sqlite:" + config.databasePath());

        try {
            try (Statement statement = connection.createStatement()) {
                statement.execute("PRAGMA busy_timeout = 5000");
                statement.execute("PRAGMA foreign_keys = ON");
                statement.execute("PRAGMA journal_mode = WAL");
                statement.execute("PRAGMA synchronous = NORMAL");
            }
            initializeSchema(connection);
            return new Store(connection);
        } catch (SQLException | IOException e) {
            try {
                connection.close();
            } catch (SQLException closeError) {
                e.addSuppressed(closeError);
            }
            throw e;
        }
    }

    private static void initializeSchema(Connection connection) throws IOException, SQLException {
        try (InputStream input = Store.class.getResourceAsStream("/schema.sql")) {
            if (input == null) {
                throw new IllegalStateException("Не найден schema.sql в ресурсах приложения.");
            }

            String schema = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            try (Statement statement = connection.createStatement()) {
                for (String sql : schema.split(";")) {
                    if (!sql.isBlank()) {
                        statement.execute(sql.trim());
                    }
                }
            }
        }
    }

    public synchronized Entry add(Kind kind, String title, Priority priority, long authorId) {
        String sql = """
                INSERT INTO entries (kind, title, priority, author_id)
                VALUES (?, ?, ?, ?)
                RETURNING id
                """;

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, kind.db());
            statement.setString(2, title);
            statement.setInt(3, priority.code());
            statement.setLong(4, authorId);

            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    throw new SQLException("SQLite не вернул ID созданной записи.");
                }
                return new Entry(result.getLong("id"), kind, title, priority, authorId);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось добавить запись", e);
        }
    }

    public synchronized List<Entry> open(Kind kind) {
        String sql = """
                SELECT id, kind, title, priority, author_id
                FROM entries
                WHERE kind = ? AND done = 0
                ORDER BY priority, created_at, id
                """;

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, kind.db());

            try (ResultSet result = statement.executeQuery()) {
                List<Entry> entries = new ArrayList<>();
                while (result.next()) {
                    entries.add(readEntry(result));
                }
                return entries;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось прочитать список", e);
        }
    }

    public synchronized Entry find(long id) {
        String sql = """
                SELECT id, kind, title, priority, author_id
                FROM entries
                WHERE id = ? AND done = 0
                """;

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? readEntry(result) : null;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось найти запись", e);
        }
    }

    public synchronized void update(long id, String title, Priority priority) {
        String sql = "UPDATE entries SET title = ?, priority = ? WHERE id = ? AND done = 0";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, title);
            statement.setInt(2, priority.code());
            statement.setLong(3, id);
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось изменить запись", e);
        }
    }

    public synchronized void updatePriority(long id, Priority priority) {
        String sql = "UPDATE entries SET priority = ? WHERE id = ? AND done = 0";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, priority.code());
            statement.setLong(2, id);
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось изменить приоритет", e);
        }
    }

    public synchronized void delete(long id) {
        try (PreparedStatement statement = connection.prepareStatement("DELETE FROM entries WHERE id = ?")) {
            statement.setLong(1, id);
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось удалить запись", e);
        }
    }

    public synchronized Integer activeMessageId(long chatId) {
        String sql = "SELECT message_id FROM active_messages WHERE chat_id = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, chatId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getInt("message_id") : null;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось получить активное сообщение", e);
        }
    }

    public synchronized void saveActiveMessageId(long chatId, int messageId) {
        String sql = """
                INSERT INTO active_messages (chat_id, message_id)
                VALUES (?, ?)
                ON CONFLICT (chat_id)
                DO UPDATE SET message_id = excluded.message_id, updated_at = CURRENT_TIMESTAMP
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, chatId);
            statement.setInt(2, messageId);
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось сохранить активное сообщение", e);
        }
    }

    public synchronized List<ActiveMessage> activeMessages() {
        String sql = "SELECT chat_id, message_id FROM active_messages";
        try (PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet result = statement.executeQuery()) {
            List<ActiveMessage> messages = new ArrayList<>();
            while (result.next()) {
                messages.add(new ActiveMessage(result.getLong("chat_id"), result.getInt("message_id")));
            }
            return messages;
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось получить активные сообщения", e);
        }
    }

    public synchronized List<ListMessage> listMessagesForChat(long chatId) {
        String sql = "SELECT chat_id, kind, message_id FROM list_messages WHERE chat_id = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, chatId);
            try (ResultSet result = statement.executeQuery()) {
                List<ListMessage> messages = new ArrayList<>();
                while (result.next()) {
                    messages.add(new ListMessage(
                            result.getLong("chat_id"),
                            Kind.fromDb(result.getString("kind")),
                            result.getInt("message_id")));
                }
                return messages;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось получить старые сообщения списка", e);
        }
    }

    public synchronized void clearListMessages(long chatId) {
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM list_messages WHERE chat_id = ?")) {
            statement.setLong(1, chatId);
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось очистить старые сообщения списка", e);
        }
    }

    public synchronized List<ListMessage> listMessages(Kind kind) {
        String sql = "SELECT chat_id, kind, message_id FROM list_messages WHERE kind = ?";

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, kind.db());

            try (ResultSet result = statement.executeQuery()) {
                List<ListMessage> messages = new ArrayList<>();
                while (result.next()) {
                    messages.add(new ListMessage(
                            result.getLong("chat_id"),
                            Kind.fromDb(result.getString("kind")),
                            result.getInt("message_id")));
                }
                return messages;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось получить сообщения списков", e);
        }
    }

    public synchronized void saveListMessage(long chatId, Kind kind, int messageId) {
        String sql = """
                INSERT INTO list_messages (chat_id, kind, message_id)
                VALUES (?, ?, ?)
                ON CONFLICT (chat_id, kind)
                DO UPDATE SET message_id = excluded.message_id, updated_at = CURRENT_TIMESTAMP
                """;

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, chatId);
            statement.setString(2, kind.db());
            statement.setInt(3, messageId);
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось сохранить сообщение списка", e);
        }
    }

    private Entry readEntry(ResultSet result) throws SQLException {
        return new Entry(
                result.getLong("id"),
                Kind.fromDb(result.getString("kind")),
                result.getString("title"),
                Priority.fromCode(result.getInt("priority")),
                result.getLong("author_id"));
    }

    @Override
    public synchronized void close() throws SQLException {
        connection.close();
    }
}
