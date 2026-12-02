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
            .connectTimeout(Duration.ofSeconds(20))
            .build();

    private final ObjectMapper json = new ObjectMapper();

    private final String baseUrl;

    public TelegramApi(String token) {
        this.baseUrl = "https://api.telegram.org/bot" + token;
    }

    public List<Incoming> getUpdates(long offset) throws IOException, InterruptedException {
        ObjectNode body = json.createObjectNode();
        body.put("offset", offset);
        body.put("timeout", 25);
        ArrayNode allowed = body.putArray("allowed_updates");
        allowed.add("message");
        JsonNode root = post("/getUpdates", body, Duration.ofSeconds(40));
        List<Incoming> updates = new ArrayList<>();
        for (JsonNode update : root.path("result")) {
            JsonNode message = update.path("message");
            JsonNode from = message.path("from");
            JsonNode chat = message.path("chat");
            if (!from.path("id").isNumber() || !chat.path("id").isNumber()) {
                continue;
            }
            String text = message.path("text").isTextual() ? message.path("text").asText() : null;
            updates.add(new Incoming(
                    update.path("update_id").asLong(),
                    chat.path("id").asLong(),
                    from.path("id").asLong(),
                    text));
        }
        return updates;
    }

    public void send(long chatId, Reply reply) throws IOException, InterruptedException {
        ObjectNode body = json.createObjectNode();
        body.put("chat_id", chatId);
        body.put("text", reply.text());
        ObjectNode markup = body.putObject("reply_markup");
        if (reply.keyboard().isEmpty()) {
            markup.put("remove_keyboard", true);
        } else {
            markup.put("resize_keyboard", true);
            ArrayNode keyboard = markup.putArray("keyboard");
            for (List<String> row : reply.keyboard()) {
                ArrayNode jsonRow = keyboard.addArray();
                for (String label : row) {
                    jsonRow.addObject().put("text", label);
                }
            }
        }
        post("/sendMessage", body, Duration.ofSeconds(20));
    }

    private JsonNode post(String method, ObjectNode body, Duration timeout) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + method))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() / 100 != 2) {
            throw new IOException("Telegram ответил HTTP " + response.statusCode());
        }
        JsonNode root = json.readTree(response.body());
        if (!root.path("ok").asBoolean(false)) {
            throw new IOException("Telegram: " + root.path("description").asText("неизвестная ошибка"));
        }
        return root;
    }

    public record Incoming(long updateId, long chatId, long userId, String text) {
    }
}
