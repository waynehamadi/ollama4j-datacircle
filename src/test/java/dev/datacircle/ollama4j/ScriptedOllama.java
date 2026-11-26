package dev.datacircle.ollama4j;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A scripted Ollama API on 127.0.0.1: {@code POST /api/chat}, plain or streamed. To the user's message it answers
 * with one call of each tool the request gives of the four Datacircle tools and {@code get_time}, with ids as
 * today's Ollama sends them. To tool messages it answers {@code Read N tool answers.} Each request is logged.
 */
final class ScriptedOllama {

    static HttpServer server;
    static final List<Map<String, Object>> requests = new CopyOnWriteArrayList<>();

    private static final String[][] CALLS = {
        {"datacircle_list_apis", "{\"query\": \"email\"}"},
        {"datacircle_best_plans", "{\"api\": \"email-finder\", \"limit\": 3}"},
        {"datacircle_search_plans", "{\"query\": \"hunter\", \"sort\": \"price\", \"limit\": 2.0, \"offset\": \"1\"}"},
        {"datacircle_provider", "{\"provider\": \"Bright Data\"}"},
        {"get_time", "{\"city\": \"Paris\"}"},
    };

    static void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/api/chat", exchange -> {
            String text = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            @SuppressWarnings("unchecked")
            Map<String, Object> body = (Map<String, Object>) Json.parse(text);
            requests.add(body);
            List<?> messages = (List<?>) body.get("messages");
            Map<?, ?> last = (Map<?, ?>) messages.get(messages.size() - 1);
            boolean stream = Boolean.TRUE.equals(body.get("stream"));
            List<String> chunks = new ArrayList<>();
            if ("tool".equals(last.get("role"))) {
                int answers = 0;
                for (int i = messages.size() - 1; i >= 0 && "tool".equals(((Map<?, ?>) messages.get(i)).get("role")); i--) {
                    answers++;
                }
                String answer = "Read " + answers + " tool answers.";
                if (stream) {
                    for (String piece : answer.split("(?<= )")) {
                        chunks.add(chunk("\"content\": " + quote(piece), false));
                    }
                    chunks.add(chunk("\"content\": \"\"", true));
                } else {
                    chunks.add(chunk("\"content\": " + quote(answer), true));
                }
            } else {
                String toolCalls = toolCalls(names(body.get("tools")));
                if (stream) {
                    chunks.add(chunk("\"content\": \"\", \"tool_calls\": " + toolCalls, false));
                    chunks.add(chunk("\"content\": \"\"", true));
                } else {
                    chunks.add(chunk("\"content\": \"\", \"tool_calls\": " + toolCalls, true));
                }
            }
            byte[] bytes = (String.join("\n", chunks) + "\n").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", stream ? "application/x-ndjson" : "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
    }

    static void stop() {
        server.stop(0);
    }

    static String host() {
        requests.clear();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** The tools' names in a request, as it sends them. */
    static List<String> names(Object tools) {
        List<String> names = new ArrayList<>();
        if (tools instanceof List) {
            for (Object tool : (List<?>) tools) {
                names.add((String) ((Map<?, ?>) ((Map<?, ?>) tool).get("function")).get("name"));
            }
        }
        return names;
    }

    /** The messages of a request of a role, their content. */
    static List<String> contents(Map<String, Object> request, String role) {
        List<String> contents = new ArrayList<>();
        for (Object message : (List<?>) request.get("messages")) {
            if (role.equals(((Map<?, ?>) message).get("role"))) {
                contents.add((String) ((Map<?, ?>) message).get("content"));
            }
        }
        return contents;
    }

    private static String toolCalls(List<String> names) {
        List<String> calls = new ArrayList<>();
        for (String[] call : CALLS) {
            if (names.contains(call[0])) {
                calls.add("{\"id\": \"call_" + (calls.size() + 1) + "\", \"function\": {\"index\": " + calls.size()
                        + ", \"name\": \"" + call[0] + "\", \"arguments\": " + call[1] + "}}");
            }
        }
        return "[" + String.join(", ", calls) + "]";
    }

    private static String chunk(String message, boolean done) {
        return "{\"model\": \"scripted\", \"created_at\": \"2026-11-26T00:00:00Z\", \"message\": {\"role\": \"assistant\", "
                + message + "}, \"done\": " + done + (done ? ", \"done_reason\": \"stop\", \"total_duration\": 1" : "")
                + "}";
    }

    private static String quote(String text) {
        StringBuilder out = new StringBuilder("\"");
        for (char c : text.toCharArray()) {
            if (c == '"' || c == '\\') {
                out.append('\\').append(c);
            } else if (c < 0x20) {
                out.append(String.format("\\u%04x", (int) c));
            } else {
                out.append(c);
            }
        }
        return out.append('"').toString();
    }
}
