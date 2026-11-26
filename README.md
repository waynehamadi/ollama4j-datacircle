# Datacircle tools for ollama4j

Find the best GTM APIs. We benchmark all the GTM APIs and we put the results on our website.

Our website: https://datacircle.dev

This library gives [ollama4j](https://github.com/ollama4j/ollama4j) four tools that call our open API, https://api.datacircle.dev/v1. You register the tools on your `Ollama` client, beside your own tools. ollama4j's chat runs each tool call the model makes. You need no key and no account.

| Tool | What the tool gives | Call |
| --- | --- | --- |
| `datacircle_list_apis` | Every GTM API on Datacircle, with the API's slug, number of plans, number of providers and best plan | `GET /apis` |
| `datacircle_best_plans` | One API's plans, sorted by score out of 100, best first. Each plan comes with a rank and a price per 1,000 calls | `GET /apis/{slug}/best` |
| `datacircle_search_plans` | Plans that match a provider or plan name, on all APIs or on one API. You can sort them by score, provider or price | `GET /plans` |
| `datacircle_provider` | The APIs a provider sells, and the provider's rank on each API | `GET /providers/{slug}` |

## Install

The library is on [JitPack](https://jitpack.io/#waynehamadi/ollama4j-datacircle). With Maven:

```xml
<repositories>
    <repository>
        <id>jitpack.io</id>
        <url>https://jitpack.io</url>
    </repository>
</repositories>

<dependency>
    <groupId>com.github.waynehamadi</groupId>
    <artifactId>ollama4j-datacircle</artifactId>
    <version>0.1.0</version>
</dependency>
```

With Gradle:

```kotlin
repositories {
    maven("https://jitpack.io")
}

dependencies {
    implementation("com.github.waynehamadi:ollama4j-datacircle:0.1.0")
}
```

You need Java 11 or later. The library calls the `io.github.ollama4j:ollama4j` your app already has. Your app needs version 1.1.5 or later. Versions 1.1.4 and older fail when Ollama sends an id with a tool call. The library adds no other dependency.

## Use the tools in a chat

Register `datacircle.tools()` on your client. Then send a chat request as usual. ollama4j sends the tools to the model, runs each tool call and sends the answers back. The last message of the model is the answer.

```java
import dev.datacircle.ollama4j.DatacircleTools;
import io.github.ollama4j.Ollama;
import io.github.ollama4j.models.chat.OllamaChatMessageRole;
import io.github.ollama4j.models.chat.OllamaChatRequest;
import io.github.ollama4j.models.chat.OllamaChatResult;

Ollama ollama = new Ollama("http://localhost:11434");
ollama.setRequestTimeoutSeconds(120);
ollama.setMaxChatToolCallRetries(6);
DatacircleTools datacircle = new DatacircleTools();
ollama.registerTools(datacircle.tools());

OllamaChatRequest request = OllamaChatRequest.builder()
        .withModel("gpt-oss:20b")
        .withMessage(OllamaChatMessageRole.USER, "Who are the 3 best providers for the email-finder API?")
        .build();
OllamaChatResult result = ollama.chat(request, null);
System.out.println(result.getResponseModel().getMessage().getResponse());
```

To stream the answer, give `chat` a token handler in place of `null`:

```java
OllamaChatResult result = ollama.chat(request,
        chunk -> System.out.print(chunk.getMessage().getResponse()));
```

By default, ollama4j runs 3 rounds of tool calls at most. A model may call one tool per round. Call `setMaxChatToolCallRetries(6)` to allow 6 rounds.

## Add your own tools

Put your tools in the same list as the four Datacircle tools. Then pass the list to the request with `withTools`. Use a client with no registered tools. ollama4j adds a client's registered tools to each request. Datacircle tools registered on the client would then run twice. Or skip the list: register your tools on the client with the Datacircle tools. Register them as tools or with the annotations of ollama4j. The code below uses `withTools`:

```java
import io.github.ollama4j.tools.Tools;
import java.util.List;
import java.util.Map;

Ollama client = new Ollama("http://localhost:11434");
client.setRequestTimeoutSeconds(120);
client.setMaxChatToolCallRetries(6);

Tools.Tool getTime = Tools.Tool.builder()
        .toolSpec(Tools.ToolSpec.builder()
                .name("get_time")
                .description("Gives the time in a city.")
                .parameters(Tools.Parameters.of(Map.of("city", Tools.Property.builder()
                        .type("string").description("The city").required(true).build())))
                .build())
        .toolFunction(arguments -> clock.timeIn((String) arguments.get("city")))
        .build();
List<Tools.Tool> tools = datacircle.tools();
tools.add(getTime);

OllamaChatResult result = client.chat(OllamaChatRequest.builder()
        .withModel("gpt-oss:20b")
        .withMessage(OllamaChatMessageRole.USER, "What time is it in Paris? And who is best for the email-finder API?")
        .withTools(tools)
        .build(), null);
```

An ollama4j `Agent` takes the client and your `tools` list: `new Agent("helper", client, "gpt-oss:20b", null, tools)`.

## Tool answers

Each tool answers in short text, with one line per API or plan. Each plan's line links to the plan's page on datacircle.dev. For example, `datacircle_best_plans` with `{"api": "email-finder", "limit": 3}` answers:

```text
Employee email (email-finder): the best 3 of 5,451 plans. Sheet: https://datacircle.dev/email-finder-api-pricing
1. Emelia, 100,000 credits per month: score 76.6/100, $4.99 per 1,000 calls, $0 per 1,000 not found, monthly. https://datacircle.dev/find-email-apis/emelia/19-monthly
2. ...
```

A failed call gets an `Error:` line that says what to try next. A tool never throws an exception. Your chat keeps going.

You can call a tool yourself: `datacircle.bestPlans("email-finder", 3)`, `datacircle.listApis("email")`, `datacircle.searchPlans(null, "hunter", "price", 5, null)` and `datacircle.provider("Bright Data")`.

## Run the tool calls yourself

Call `setMaxChatToolCallRetries(0)` on the client to run the tool calls yourself. `datacircle.runToolCalls(message, ownTools)` returns one tool message for each tool call in the model's message. Calls to Datacircle tools go to the Datacircle API. Calls to your tools run your functions. For a call to an unknown tool, you get an `Error:` line.

The code below needs your `client` and a `tools` list that holds the Datacircle tools and your own tools. The code passes the tools with `withTools` and registers none on the client. Each chat request also sends the tools registered on the client. If you register the tools there too, the model sees each tool twice.

```java
import io.github.ollama4j.models.chat.OllamaChatMessage;

client.setMaxChatToolCallRetries(0);
OllamaChatRequest request = OllamaChatRequest.builder()
        .withModel("gpt-oss:20b")
        .withMessage(OllamaChatMessageRole.USER, "What time is it in Paris? And who is best for the email-finder API?")
        .withTools(tools)
        .build();
OllamaChatResult result = client.chat(request, null);
while (true) {
    List<OllamaChatMessage> answers = datacircle.runToolCalls(result.getResponseModel().getMessage(), List.of(getTime));
    if (answers.isEmpty()) {
        break;
    }
    request.getMessages().addAll(answers);
    result = client.chat(request, null);
}
System.out.println(result.getResponseModel().getMessage().getResponse());
```

The request keeps each model message in the request's chat history. Each pass of the loop adds the tool messages to the request. Then the loop calls `client.chat` again. The loop stops when the model asks for no more tool calls.

## Options

`new DatacircleTools(baseUrl, timeout)` sets another base URL or another timeout. The defaults are `https://api.datacircle.dev/v1` and 30 seconds.

You can make 60 calls a minute to the API from one IP address. The API's spec is at https://api.datacircle.dev/v1/openapi.json.

## Tests

```bash
./mvnw test                      # offline, on a local server
DATACIRCLE_LIVE=1 ./mvnw test    # also calls each tool on the live API
```

## License

MIT
