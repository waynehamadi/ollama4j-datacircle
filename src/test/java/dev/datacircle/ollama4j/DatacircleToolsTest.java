package dev.datacircle.ollama4j;

import static dev.datacircle.ollama4j.FakeDatacircle.requests;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.ollama4j.models.chat.OllamaChatMessage;
import io.github.ollama4j.models.chat.OllamaChatMessageRole;
import io.github.ollama4j.models.chat.OllamaChatToolCalls;
import io.github.ollama4j.tools.OllamaToolCallsFunction;
import io.github.ollama4j.tools.Tools;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DatacircleToolsTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private DatacircleTools tools;

    @BeforeAll
    static void start() throws IOException {
        FakeDatacircle.start();
    }

    @AfterAll
    static void stop() {
        FakeDatacircle.stop();
    }

    @BeforeEach
    void setUp() {
        tools = FakeDatacircle.tools();
    }

    @Test
    void listsApisAndFiltersThemByWords() {
        assertEquals(
                "- Employee email (email-finder): 5,444 plans from 300 providers. Best: Emelia, 100,000 credits per "
                        + "month, score 76.6/100, $4.99 per 1,000.\n"
                        + "- Company profile (linkedin-company): 1 plan from 1 provider.\n"
                        + "2 of 2 APIs. Pass a slug to datacircle_best_plans or datacircle_search_plans.",
                tools.listApis(null));
        assertTrue(call("datacircle_list_apis", "{\"query\": \"EMAIL finder\"}").contains("1 of 2 APIs."));
        assertEquals(
                "No API's name or slug holds every word of \"zzz\". Leave the query empty to list 2 APIs.",
                call("datacircle_list_apis", "{\"query\": \" zzz \"}"));
    }

    @Test
    void givesTheBestPlans() {
        assertEquals(
                "Employee email (email-finder): the best 1 of 5,444 plans. "
                        + "Sheet: https://datacircle.dev/email-finder-api-pricing\n"
                        + "1. Emelia, Pro: score 76.6/100, $4.99 per 1,000 calls, $0 per 1,000 not found, monthly, "
                        + "median 812 ms. https://datacircle.dev/find-email-apis/emelia/pro",
                tools.bestPlans(" Email-Finder ", 3));
        assertEquals(List.of("/v1/apis/email-finder/best?limit=3"), requests);
    }

    @Test
    void searchesThePlans() {
        assertEquals(
                "Found 2 plans; showing 2 to 2.\n"
                        + "- Hunter, Starter (People search): rank 18, not scored, no listed price. "
                        + "https://datacircle.dev/p/hunter",
                tools.searchPlans("people search", "hunter io", "Price", 5, 1));
        assertEquals(List.of("/v1/plans?sort=price&limit=5&offset=1&api=people+search&query=hunter+io"), requests);
    }

    @Test
    void givesAProvidersRanks() {
        assertEquals(
                "Bright Data (https://brightdata.com) sells 2 APIs. Its rank among each API's providers:\n"
                        + "- Employee profile (linkedin-profile): rank 3, 2 plans. Best: Growth, score 71.3/100, "
                        + "$1.05 per 1,000 records.\n"
                        + "- SERP (serp): not ranked, 0 plans.",
                call("datacircle_provider", "{\"provider\": \"Bright Data\"}"));
        assertEquals(List.of("/v1/providers/bright-data"), requests);
    }

    @Test
    void callTakesTheArgumentsAsOllama4jReadsThem() {
        assertTrue(call("datacircle_search_plans",
                        "{\"api\": null, \"query\": \"hunter\", \"sort\": null, \"limit\": \"5\", \"offset\": null}")
                .startsWith("Found 2 plans"));
        assertEquals(List.of("/v1/plans?sort=score&limit=5&offset=0&query=hunter"), requests);
        assertTrue(call("datacircle_best_plans", "{\"api\": \"email-finder\", \"limit\": 2.0}")
                .startsWith("Employee email (email-finder): the best 1"));
        assertTrue(tools.call("datacircle_list_apis", null).get().contains("2 of 2 APIs"));
        assertEquals(Optional.empty(), tools.call("get_weather", Collections.emptyMap()));
        assertEquals(Optional.empty(), tools.call(null, null));
    }

    @Test
    void saysWhatWentWrong() {
        assertEquals(
                "Error: Datacircle API request failed: HTTP 404. no API has the slug nope. "
                        + "Call datacircle_list_apis for every API's slug.",
                call("datacircle_best_plans", "{\"api\": \"nope\", \"limit\": null}"));
        assertEquals(
                "Error: Datacircle API request failed: HTTP 429. too many calls. The API allows 60 calls a minute "
                        + "from one address. Retry in a minute.",
                call("datacircle_search_plans", "{\"query\": \"busy\"}"));
        assertEquals("Error: The Datacircle API returned invalid JSON.", call("datacircle_best_plans", "{\"api\": \"broken\"}"));
        assertEquals("Error: limit must be between 1 and 50", call("datacircle_best_plans", "{\"api\": \"email-finder\", \"limit\": 51}"));
        assertEquals("Error: limit must be a whole number", call("datacircle_best_plans", "{\"api\": \"email-finder\", \"limit\": 2.5}"));
        assertEquals("Error: limit must be a whole number", call("datacircle_best_plans", "{\"api\": \"email-finder\", \"limit\": \"many\"}"));
        assertEquals("Error: sort must be one of [price, provider, score]", call("datacircle_search_plans", "{\"sort\": \"x\"}"));
        assertEquals("Error: offset must be 0 or more", call("datacircle_search_plans", "{\"offset\": -1}"));
        assertEquals("Error: api must not be empty", call("datacircle_best_plans", "{\"api\": \" \"}"));
        assertEquals("Error: api must not be empty", tools.bestPlans(null, null));
        assertEquals("Error: provider must not be empty", call("datacircle_provider", "{}"));
        assertEquals("Error: query must be a string", call("datacircle_list_apis", "{\"query\": [\"email\"]}"));
        assertTrue(call("datacircle_provider", "{\"provider\": \"北京\"}")
                .startsWith("Error: Datacircle writes each provider's name in Latin letters"));
        assertTrue(requests.stream().noneMatch(r -> r.contains("limit=51")));
    }

    @Test
    void saysWhenTheApiIsUnreachable() {
        DatacircleTools offline = new DatacircleTools("http://127.0.0.1:1/v1", Duration.ofSeconds(2));
        assertEquals(
                "Error: The Datacircle API refused the connection. Check the network and the base URL.",
                offline.listApis(null));
    }

    @Test
    void toolsAreFourSpecsEachWithItsFunction() throws Exception {
        List<Tools.Tool> specs = tools.tools();
        assertEquals(DatacircleTools.NAMES,
                specs.stream().map(t -> t.getToolSpec().getName()).collect(Collectors.toList()));
        for (Tools.Tool tool : specs) {
            assertEquals("function", tool.getType());
            assertFalse(tool.getToolSpec().getDescription().isBlank());
            assertTrue(tool.getToolFunction() != null, tool.getToolSpec().getName());
        }
        Tools.Tool search = specs.get(2);
        assertEquals(List.of("api", "query", "sort", "limit", "offset"),
                new ArrayList<>(search.getToolSpec().getParameters().getProperties().keySet()));
        assertEquals("integer", search.getToolSpec().getParameters().getProperties().get("limit").getType());
        assertEquals(List.of("score", "provider", "price"),
                search.getToolSpec().getParameters().getProperties().get("sort").getEnumValues());
        assertEquals(List.of(), search.getToolSpec().getParameters().getRequired());
        assertEquals(List.of("api"), specs.get(1).getToolSpec().getParameters().getRequired());
        assertEquals(List.of("provider"), specs.get(3).getToolSpec().getParameters().getRequired());

        // As ollama4j sends them: each tool's function left out, its sort's values as enum.
        String json = MAPPER.writeValueAsString(specs);
        assertFalse(json.contains("toolFunction"), json);
        assertTrue(json.startsWith("[{\"type\":\"function\","), json);
        assertTrue(json.contains("\"function\":{\"name\":\"datacircle_list_apis\""), json);
        assertTrue(json.contains("\"enum\":[\"score\",\"provider\",\"price\"]"), json);
        assertTrue(json.contains("\"required\":[\"api\"]"), json);

        // A new list each time, which ollama4j's chat adds the registered tools to.
        assertNotSame(specs, tools.tools());
        specs.add(Tools.Tool.builder().toolSpec(Tools.ToolSpec.builder().name("get_time").build()).build());
        assertEquals(4, tools.tools().size());
        assertTrue(tools.handles("datacircle_provider"));
        assertFalse(tools.handles("get_time"));
        assertFalse(tools.handles(null));
    }

    @Test
    void eachFunctionAnswersAndNeverThrows() {
        List<Tools.Tool> specs = tools.tools();
        assertTrue(String.valueOf(specs.get(0).getToolFunction().apply(args("{\"query\": \"email\"}")))
                .contains("1 of 2 APIs."));
        assertTrue(String.valueOf(specs.get(1).getToolFunction().apply(args("{\"api\": \"email-finder\", \"limit\": 1}")))
                .startsWith("Employee email (email-finder): the best 1"));
        assertTrue(String.valueOf(specs.get(2).getToolFunction().apply(args("{\"query\": \"hunter\"}")))
                .startsWith("Found 2 plans"));
        assertTrue(String.valueOf(specs.get(3).getToolFunction().apply(args("{\"provider\": \"bright-data\"}")))
                .startsWith("Bright Data (https://brightdata.com) sells 2 APIs."));
        assertEquals("Error: provider must not be empty", specs.get(3).getToolFunction().apply(null));
        assertEquals(List.of("/v1/apis", "/v1/apis/email-finder/best?limit=1",
                "/v1/plans?sort=score&limit=10&offset=0&query=hunter", "/v1/providers/bright-data"), requests);
    }

    @Test
    void runToolCallsAnswersEachCallInOrderWithOneToolMessageEach() {
        Tools.Tool clock = Tools.Tool.builder()
                .toolSpec(Tools.ToolSpec.builder().name("get_time").description("Gives the time in a city.").build())
                .toolFunction(arguments -> "12:00 in " + arguments.get("city"))
                .build();
        Tools.Tool broken = Tools.Tool.builder()
                .toolSpec(Tools.ToolSpec.builder().name("get_weather").description("Gives the weather.").build())
                .toolFunction(arguments -> {
                    throw new IllegalStateException("the weather service is down");
                })
                .build();
        OllamaChatMessage message = assistant(
                toolCall("datacircle_best_plans", "{\"api\": \"email-finder\", \"limit\": 3}"),
                toolCall("get_time", "{\"city\": \"Paris\"}"),
                toolCall("datacircle_provider", "{\"provider\": \"Bright Data\"}"),
                toolCall("get_news", "{}"),
                toolCall("get_weather", null));
        List<OllamaChatMessage> answers = tools.runToolCalls(message, Arrays.asList(clock, broken));
        assertEquals(5, answers.size());
        assertTrue(answers.stream().allMatch(a -> a.getRole() == OllamaChatMessageRole.TOOL));
        assertTrue(answers.get(0).getResponse().startsWith("Employee email (email-finder): the best 1 of 5,444 plans."));
        assertEquals("12:00 in Paris", answers.get(1).getResponse());
        assertTrue(answers.get(2).getResponse().startsWith("Bright Data (https://brightdata.com) sells 2 APIs."));
        assertEquals("Error: no tool is named get_news here.", answers.get(3).getResponse());
        assertEquals("Error: the weather service is down", answers.get(4).getResponse());
        assertEquals(List.of("/v1/apis/email-finder/best?limit=3", "/v1/providers/bright-data"), requests);

        List<OllamaChatMessage> alone = tools.runToolCalls(assistant(toolCall("get_time", "{}")));
        assertEquals("Error: no tool is named get_time here.", alone.get(0).getResponse());
        assertEquals(List.of(), tools.runToolCalls(new OllamaChatMessage(OllamaChatMessageRole.ASSISTANT, "Hi.")));
        assertEquals(List.of(), tools.runToolCalls(null));
    }

    private String call(String name, String arguments) {
        return tools.call(name, args(arguments)).get();
    }

    /** The arguments as ollama4j reads them with Jackson: Integer, Long, Double, String, List, Map, null. */
    static Map<String, Object> args(String json) {
        if (json == null) {
            return null;
        }
        try {
            return MAPPER.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (IOException e) {
            throw new IllegalArgumentException(e);
        }
    }

    private static OllamaChatToolCalls toolCall(String name, String arguments) {
        OllamaChatToolCalls call = new OllamaChatToolCalls();
        call.setFunction(new OllamaToolCallsFunction(name, args(arguments)));
        return call;
    }

    private static OllamaChatMessage assistant(OllamaChatToolCalls... calls) {
        OllamaChatMessage message = new OllamaChatMessage(OllamaChatMessageRole.ASSISTANT, "");
        message.setToolCalls(Arrays.asList(calls));
        return message;
    }
}
