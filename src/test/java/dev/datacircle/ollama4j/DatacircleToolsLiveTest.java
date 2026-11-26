package dev.datacircle.ollama4j;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ollama4j.Ollama;
import io.github.ollama4j.models.chat.OllamaChatMessageRole;
import io.github.ollama4j.models.chat.OllamaChatRequest;
import io.github.ollama4j.models.chat.OllamaChatResult;
import io.github.ollama4j.tools.ToolFunction;
import io.github.ollama4j.tools.Tools;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** On the live API, then through ollama4j's chat with gpt-oss:120b at ollama.com. DATACIRCLE_LIVE=1 runs them. */
@EnabledIfEnvironmentVariable(named = "DATACIRCLE_LIVE", matches = "1")
class DatacircleToolsLiveTest {

    private static final String TASK = "Use each of your four Datacircle tools once, then answer in two lines: "
            + "list the APIs whose name holds email, give the 3 best plans of the email-finder API, search the "
            + "plans for hunter sorted by price (3 of them), and give the provider Bright Data's ranks.";

    private final DatacircleTools tools = new DatacircleTools();

    @Test
    void eachToolOnTheLiveApi() {
        String apis = tools.listApis("email");
        assertTrue(apis.contains("(email-finder):"), apis);
        String best = tools.bestPlans("email-finder", 3);
        assertTrue(best.startsWith("Employee email (email-finder): the best 3 of "), best);
        assertTrue(best.contains("https://datacircle.dev/"), best);
        String search = tools.searchPlans(null, "hunter", "price", 3, null);
        assertTrue(search.startsWith("Found "), search);
        String provider = tools.provider("Bright Data");
        assertTrue(provider.startsWith("Bright Data (https://brightdata.com) sells "), provider);
        String unknown = tools.bestPlans("nope", 1);
        assertTrue(unknown.startsWith("Error: Datacircle API request failed: HTTP 404."), unknown);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "OLLAMA_API_KEY", matches = ".+")
    void gptOssAtOllamaComCallsEachToolThroughTheChat() throws Exception {
        for (boolean streamed : new boolean[] {false, true}) {
            Map<String, String> answers = new ConcurrentHashMap<>();
            Ollama ollama = new Ollama("https://ollama.com");
            ollama.setBearerAuth(System.getenv("OLLAMA_API_KEY"));
            ollama.setRequestTimeoutSeconds(300);
            ollama.setMaxChatToolCallRetries(6);
            ollama.registerTools(recorded(answers));
            StringBuilder tokens = new StringBuilder();
            OllamaChatResult result = ollama.chat(OllamaChatRequest.builder()
                    .withModel("gpt-oss:120b")
                    .withMessage(OllamaChatMessageRole.USER, TASK)
                    .build(), streamed ? chunk -> tokens.append(chunk.getMessage().getResponse()) : null);

            String text = result.getResponseModel().getMessage().getResponse();
            System.out.println((streamed ? "streamed" : "plain") + ": " + new TreeMap<>(answers).keySet() + "\n" + text);
            assertEquals(DatacircleTools.NAMES.size(), answers.size(), answers.keySet().toString());
            answers.forEach((name, answer) -> assertFalse(answer.startsWith("Error:"), name + ": " + answer));
            assertFalse(text.isBlank());
            if (streamed) {
                assertFalse(tokens.toString().isBlank());
            }
        }
    }

    /** The four tools, each answer kept by its tool's name. */
    private List<Tools.Tool> recorded(Map<String, String> answers) {
        List<Tools.Tool> list = tools.tools();
        for (Tools.Tool tool : list) {
            ToolFunction function = tool.getToolFunction();
            String name = tool.getToolSpec().getName();
            tool.setToolFunction(arguments -> {
                Object answer = function.apply(arguments);
                answers.put(name, String.valueOf(answer));
                return answer;
            });
        }
        return list;
    }
}
