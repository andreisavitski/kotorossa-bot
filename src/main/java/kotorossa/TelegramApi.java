package kotorossa;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

public final class TelegramApi {
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();
    private final ObjectMapper json = new ObjectMapper();
    private final String baseUrl;

    public TelegramApi(String token) {
        baseUrl = "https://api.telegram.org/bot" + token + "/";
    }

    public void setCommands() throws IOException, InterruptedException {
        ObjectNode body = json.createObjectNode();
        ArrayNode commands = body.putArray("commands");
        addCommand(commands, "start", "Показать главное меню");
        addCommand(commands, "buy", "Открыть покупки");
        addCommand(commands, "plan", "Открыть дела");
        addCommand(commands, "help", "Помощь");
        post("setMyCommands", body, Duration.ofSeconds(15));
    }

    private void addCommand(ArrayNode commands, String command, String description) {
        ObjectNode item = commands.addObject();
        item.put("command", command);
        item.put("description", description);
    }

    public List<Incoming> getUpdates(long offset) throws IOException, InterruptedException {
        ObjectNode body = json.createObjectNode();
        body.put("offset", offset);
        body.put("timeout", 25);

        ArrayNode allowed = body.putArray("allowed_updates");
        allowed.add("message");
        allowed.add("callback_query");

        JsonNode root = post("getUpdates", body, Duration.ofSeconds(40));
        List<Incoming> updates = new ArrayList<>();

        for (JsonNode update : root.path("result")) {
            long updateId = update.path("update_id").asLong();
            JsonNode message = update.path("message");

            if (message.isObject()) {
                JsonNode from = message.path("from");
                JsonNode chat = message.path("chat");
                if (from.path("id").isNumber() && chat.path("id").isNumber()) {
                    String text = message.path("text").isTextual() ? message.path("text").asText() : null;
                    updates.add(new Incoming(
                            updateId,
                            chat.path("id").asLong(),
                            from.path("id").asLong(),
                            text,
                            null,
                            null,
                            message.path("message_id").asInt()));
                }
                continue;
            }

            JsonNode callback = update.path("callback_query");
            JsonNode from = callback.path("from");
            JsonNode chat = callback.path("message").path("chat");
            if (from.path("id").isNumber() && chat.path("id").isNumber()) {
                updates.add(new Incoming(
                        updateId,
                        chat.path("id").asLong(),
                        from.path("id").asLong(),
                        null,
                        callback.path("id").asText(),
                        callback.path("data").asText(),
                        0));
            }
        }
        return updates;
    }

    public int sendMessage(long chatId, String text, List<List<Button>> inlineKeyboard)
            throws IOException, InterruptedException {
        ObjectNode body = json.createObjectNode();
        body.put("chat_id", chatId);
        body.put("text", text);

        if (inlineKeyboard != null && !inlineKeyboard.isEmpty()) {
            body.set("reply_markup", inlineMarkup(inlineKeyboard));
        }

        return post("sendMessage", body, Duration.ofSeconds(20))
                .path("result").path("message_id").asInt();
    }

    public void sendMessageWithReplyKeyboard(long chatId, String text, List<List<String>> keyboard)
            throws IOException, InterruptedException {
        ObjectNode body = json.createObjectNode();
        body.put("chat_id", chatId);
        body.put("text", text);
        body.set("reply_markup", replyKeyboard(keyboard));
        post("sendMessage", body, Duration.ofSeconds(20));
    }

    public void editMessage(long chatId, int messageId, String text, List<List<Button>> keyboard)
            throws IOException, InterruptedException {
        ObjectNode body = json.createObjectNode();
        body.put("chat_id", chatId);
        body.put("message_id", messageId);
        body.put("text", text);
        body.set("reply_markup", inlineMarkup(keyboard));

        try {
            post("editMessageText", body, Duration.ofSeconds(20));
        } catch (IOException e) {
            if (e.getMessage() == null || !e.getMessage().contains("message is not modified")) {
                throw e;
            }
        }
    }

    public void deleteMessage(long chatId, int messageId) throws IOException, InterruptedException {
        ObjectNode body = json.createObjectNode();
        body.put("chat_id", chatId);
        body.put("message_id", messageId);
        post("deleteMessage", body, Duration.ofSeconds(10));
    }

    public void answerCallback(String callbackId) throws IOException, InterruptedException {
        ObjectNode body = json.createObjectNode();
        body.put("callback_query_id", callbackId);
        post("answerCallbackQuery", body, Duration.ofSeconds(10));
    }

    private ObjectNode replyKeyboard(List<List<String>> keyboard) {
        ObjectNode markup = json.createObjectNode();
        ArrayNode rows = markup.putArray("keyboard");

        for (List<String> row : keyboard) {
            ArrayNode buttons = rows.addArray();
            for (String label : row) {
                buttons.addObject().put("text", label);
            }
        }

        markup.put("resize_keyboard", true);
        markup.put("one_time_keyboard", false);
        markup.put("input_field_placeholder", "Выберите действие");
        return markup;
    }

    private ObjectNode inlineMarkup(List<List<Button>> keyboard) {
        ObjectNode markup = json.createObjectNode();
        ArrayNode rows = markup.putArray("inline_keyboard");

        for (List<Button> row : keyboard) {
            ArrayNode buttons = rows.addArray();
            for (Button button : row) {
                ObjectNode item = buttons.addObject();
                item.put("text", button.text());
                item.put("callback_data", button.callbackData());
            }
        }
        return markup;
    }

    private JsonNode post(String method, ObjectNode body, Duration timeout)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + method))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build();

        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        JsonNode root = json.readTree(response.body());

        if (response.statusCode() / 100 != 2 || !root.path("ok").asBoolean(false)) {
            throw new IOException("Telegram API " + method + ": "
                    + root.path("description").asText("HTTP " + response.statusCode()));
        }
        return root;
    }

    public record Button(String text, String callbackData) {
    }

    public record Incoming(
            long updateId,
            long chatId,
            long userId,
            String text,
            String callbackId,
            String callbackData,
            int messageId) {
    }
}
