package dev.datacircle.ollama4j;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ollama4j.Ollama;
import io.github.ollama4j.agent.Agent;
import io.github.ollama4j.models.chat.OllamaChatMessage;
import io.github.ollama4j.models.chat.OllamaChatMessageRole;
import io.github.ollama4j.models.chat.OllamaChatRequest;
import io.github.ollama4j.models.chat.OllamaChatResult;
import io.github.ollama4j.models.generate.OllamaGenerateRequest;
import io.github.ollama4j.models.response.OllamaResult;
import io.github.ollama4j.tools.Tools;
import io.github.ollama4j.tools.annotations.ToolProperty;
import io.github.ollama4j.tools.annotations.ToolSpec;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Each way ollama4j calls tools, on a scripted Ollama API and the fake Datacircle API, both on 127.0.0.1. */
class ChatPathsTest {

    private static final String QUESTION = "Who are the 3 best providers for the email-finder API?";
    private static final List<String> FOUR_CALLS = List.of("/v1/apis", "/v1/apis/email-finder/best?limit=3",
            "/v1/plans?sort=price&limit=2&offset=1&query=hunter", "/v1/providers/bright-data");

    private DatacircleTools datacircle;
    private Ollama ollama;

    @BeforeAll
    static void start() throws IOException {
        FakeDatacircle.start();
        ScriptedOllama.start();
    }

    @AfterAll
    static void stop() {
        ScriptedOllama.stop();
        FakeDatacircle.stop();
    }

    @BeforeEach
    void setUp() {
        datacircle = FakeDatacircle.tools();
        ollama = new Ollama(ScriptedOllama.host());
    }

    @Test
    void registeredToolsInAChat() throws Exception {
        ollama.registerTools(datacircle.tools());
        OllamaChatResult result = ollama.chat(question(), null);

        assertEquals("Read 4 tool answers.", result.getResponseModel().getMessage().getResponse());
        assertEquals(2, ScriptedOllama.requests.size());
        assertEquals(DatacircleTools.NAMES, ScriptedOllama.names(ScriptedOllama.requests.get(0).get("tools")));
        assertFourAnswers(ScriptedOllama.contents(ScriptedOllama.requests.get(1), "tool"));
        assertEquals(FOUR_CALLS, FakeDatacircle.requests);
        assertSchemasAsSent(ScriptedOllama.requests.get(0).get("tools"));
    }

    @Test
    void registeredToolsInAStreamedChat() throws Exception {
        ollama.registerTools(datacircle.tools());
        StringBuilder streamed = new StringBuilder();
        OllamaChatResult result = ollama.chat(question(),
                chunk -> streamed.append(chunk.getMessage().getResponse()));

        assertEquals("Read 4 tool answers.", result.getResponseModel().getMessage().getResponse());
        assertEquals("Read 4 tool answers.", streamed.toString());
        assertEquals(Boolean.TRUE, ScriptedOllama.requests.get(0).get("stream"));
        assertFourAnswers(ScriptedOllama.contents(ScriptedOllama.requests.get(1), "tool"));
        assertEquals(FOUR_CALLS, FakeDatacircle.requests);
    }

    @Test
    void theRequestsToolsBesideTheAppsOwn() throws Exception {
        List<Tools.Tool> tools = datacircle.tools();
        tools.add(clock());
        OllamaChatResult result = ollama.chat(question().withTools(tools), null);

        assertEquals("Read 5 tool answers.", result.getResponseModel().getMessage().getResponse());
        List<String> answers = ScriptedOllama.contents(ScriptedOllama.requests.get(1), "tool");
        assertFourAnswers(answers.subList(0, 4));
        assertEquals("[TOOL_RESULTS] get_time(city): 12:00 in Paris [/TOOL_RESULTS]", answers.get(4));
    }

    @Test
    void besideTheAppsAnnotatedTools() throws Exception {
        ollama.registerAnnotatedTools(new Clock());
        ollama.registerTools(datacircle.tools());
        OllamaChatResult result = ollama.chat(question(), null);

        assertEquals("Read 5 tool answers.", result.getResponseModel().getMessage().getResponse());
        List<String> sent = ScriptedOllama.names(ScriptedOllama.requests.get(0).get("tools"));
        assertEquals(5, sent.size());
        assertTrue(sent.containsAll(DatacircleTools.NAMES) && sent.contains("get_time"), sent.toString());
        List<String> answers = ScriptedOllama.contents(ScriptedOllama.requests.get(1), "tool");
        assertFourAnswers(answers.subList(0, 4));
        assertEquals("[TOOL_RESULTS] get_time(city): 12:00 in Paris [/TOOL_RESULTS]", answers.get(4));
    }

    @Test
    void anAgentsTools() throws Exception {
        List<Tools.Tool> tools = datacircle.tools();
        tools.add(clock());
        Agent agent = new Agent("helper", ollama, "scripted", "Answer in one line.", tools);
        agent.interact(QUESTION, null);

        assertEquals(2, ScriptedOllama.requests.size());
        assertEquals("system", ((Map<?, ?>) ((List<?>) ScriptedOllama.requests.get(0).get("messages")).get(0)).get("role"));
        List<String> answers = ScriptedOllama.contents(ScriptedOllama.requests.get(1), "tool");
        assertEquals(5, answers.size());
        assertFourAnswers(answers.subList(0, 4));
        assertEquals(FOUR_CALLS, FakeDatacircle.requests);
    }

    @Test
    void aGenerateWithTools() throws Exception {
        OllamaResult result = ollama.generate(OllamaGenerateRequest.builder()
                .withModel("scripted")
                .withPrompt(QUESTION)
                .withTools(datacircle.tools())
                .withUseTools(true)
                .build(), null);

        assertEquals("Read 4 tool answers.", result.getResponse());
        assertFourAnswers(ScriptedOllama.contents(ScriptedOllama.requests.get(1), "tool"));
        assertEquals(FOUR_CALLS, FakeDatacircle.requests);
    }

    @Test
    void theAppsOwnLoop() throws Exception {
        ollama.setMaxChatToolCallRetries(0);
        List<Tools.Tool> own = new ArrayList<>(List.of(clock()));
        List<Tools.Tool> tools = datacircle.tools();
        tools.addAll(own);
        OllamaChatRequest request = question().withTools(tools);

        OllamaChatResult result = ollama.chat(request, null);
        int rounds = 0;
        while (true) {
            List<OllamaChatMessage> answers = datacircle.runToolCalls(result.getResponseModel().getMessage(), own);
            if (answers.isEmpty()) {
                break;
            }
            rounds++;
            request.getMessages().addAll(answers);
            result = ollama.chat(request, null);
        }

        assertEquals(1, rounds);
        assertEquals("Read 5 tool answers.", result.getResponseModel().getMessage().getResponse());
        List<String> answers = ScriptedOllama.contents(ScriptedOllama.requests.get(1), "tool");
        assertTrue(answers.get(0).startsWith("- Employee email (email-finder): 5,444 plans"), answers.get(0));
        assertTrue(answers.get(1).startsWith("Employee email (email-finder): the best 1 of 5,444 plans."), answers.get(1));
        assertTrue(answers.get(2).startsWith("Found 2 plans; showing 2 to 2."), answers.get(2));
        assertTrue(answers.get(3).startsWith("Bright Data (https://brightdata.com) sells 2 APIs."), answers.get(3));
        assertEquals("12:00 in Paris", answers.get(4));
        assertEquals(FOUR_CALLS, FakeDatacircle.requests);
    }

    private static OllamaChatRequest question() {
        return OllamaChatRequest.builder()
                .withModel("scripted")
                .withMessage(OllamaChatMessageRole.USER, QUESTION)
                .build();
    }

    private static Tools.Tool clock() {
        return Tools.Tool.builder()
                .toolSpec(Tools.ToolSpec.builder()
                        .name("get_time")
                        .description("Gives the time in a city.")
                        .parameters(Tools.Parameters.of(Map.of("city",
                                Tools.Property.builder().type("string").description("The city").required(true).build())))
                        .build())
                .toolFunction(arguments -> "12:00 in " + arguments.get("city"))
                .build();
    }

    /** An app's own tool, as ollama4j's annotations give one. */
    public static class Clock {
        @ToolSpec(name = "get_time", desc = "Gives the time in a city.")
        public String time(@ToolProperty(name = "city", desc = "The city") String city) {
            return "12:00 in " + city;
        }
    }

    /** The four Datacircle answers, as ollama4j's chat sends each back to the model. */
    private static void assertFourAnswers(List<String> answers) {
        assertEquals(4, answers.size(), answers.toString());
        assertTrue(answers.get(0).startsWith("[TOOL_RESULTS] datacircle_list_apis(query): - Employee email "
                + "(email-finder): 5,444 plans from 300 providers."), answers.get(0));
        assertTrue(answers.get(0).contains("1 of 2 APIs."), answers.get(0));
        assertTrue(answers.get(1).startsWith("[TOOL_RESULTS] datacircle_best_plans(api, limit): Employee email "
                + "(email-finder): the best 1 of 5,444 plans."), answers.get(1));
        assertTrue(answers.get(1).contains("1. Emelia, Pro: score 76.6/100"), answers.get(1));
        assertTrue(answers.get(2).startsWith("[TOOL_RESULTS] datacircle_search_plans(query, sort, limit, offset): "
                + "Found 2 plans; showing 2 to 2."), answers.get(2));
        assertTrue(answers.get(3).startsWith("[TOOL_RESULTS] datacircle_provider(provider): Bright Data "
                + "(https://brightdata.com) sells 2 APIs."), answers.get(3));
        assertTrue(answers.stream().allMatch(a -> a.endsWith(" [/TOOL_RESULTS]")));
    }

    /** The tools as ollama4j sends them: each a function, its arguments' types, required ones and sort's values. */
    private static void assertSchemasAsSent(Object tools) {
        Map<?, ?> search = (Map<?, ?>) ((Map<?, ?>) ((List<?>) tools).get(2)).get("function");
        assertEquals("function", ((Map<?, ?>) ((List<?>) tools).get(2)).get("type"));
        Map<?, ?> parameters = (Map<?, ?>) search.get("parameters");
        Map<?, ?> properties = (Map<?, ?>) parameters.get("properties");
        assertEquals(List.of("api", "query", "sort", "limit", "offset"), new ArrayList<>(properties.keySet()));
        assertEquals("integer", ((Map<?, ?>) properties.get("limit")).get("type"));
        assertEquals(List.of("score", "provider", "price"), ((Map<?, ?>) properties.get("sort")).get("enum"));
        Map<?, ?> best = (Map<?, ?>) ((Map<?, ?>) ((List<?>) tools).get(1)).get("function");
        assertEquals(List.of("api"), ((Map<?, ?>) best.get("parameters")).get("required"));
    }
}
