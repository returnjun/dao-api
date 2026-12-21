package daoha.top.infrastructure.adapter.port;

import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.channel.model.valobj.ChannelTypeVO;
import daoha.top.domain.gateway.model.entity.ProxyRequestEntity;
import daoha.top.domain.gateway.model.valobj.ModelCapability;
import daoha.top.domain.gateway.model.valobj.ModelTestTypeVO;
import okhttp3.Request;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static daoha.top.domain.channel.model.valobj.ChannelTypeVO.*;
import static org.junit.jupiter.api.Assertions.*;

class ModelTestAdaptorTest {
    private static ProxyRequestEntity request(ChannelTypeVO type, String model) {
        var value = ModelCapability.infer(type, type.getDefaultBaseUrl(), model);
        var test = ModelTestTypeVO.fromValue(value.testType());
        assertNotNull(test);
        return ProxyRequestEntity.builder().modelTestType(test).model(model).body(test.createBody(model)).build();
    }

    @Test
    void routesByModelFamilyWithExactlyOneOpenAiVersionPrefix() {
        var adaptor = new OpenAIAdaptor();
        for (String suffix : List.of("", "/", "/v1", "/v1/")) {
            var channel = ChannelEntity.builder().type(OPENAI).baseUrl("https://api.openai.com" + suffix).build();
            var endpoints = Map.of("gpt-6-luna", "/responses", "gpt-4o", "/chat/completions",
                    "gpt-image-2", "/images/generations", "text-embedding-3-small", "/embeddings",
                    "omni-moderation-latest", "/moderations");
            endpoints.forEach((model, path) -> {
                var test = adaptor.buildModelTestRequest(channel, request(OPENAI, model));
                assertEquals(OPENAI.getDefaultBaseUrl() + path, test.url());
            });
        }
    }

    @Test
    void capsTestOutputAndDoesNotMutateTheOriginalTestBody() {
        var chat = request(OPENAI, "gpt-4o-mini");
        var channel = ChannelEntity.builder().type(OPENAI).baseUrl(OPENAI.getDefaultBaseUrl()).build();
        var test = new OpenAIAdaptor().buildModelTestRequest(channel, chat);
        assertEquals(ModelTestTypeVO.OUTPUT_LIMIT, ((Map<?, ?>) test.body()).get("max_completion_tokens"));
        assertFalse(((Map<?, ?>) test.body()).containsKey("max_tokens"));
        assertTrue(((Map<?, ?>) chat.getBody()).containsKey("max_tokens"));
        assertEquals(ModelTestTypeVO.OUTPUT_LIMIT, ModelTestTypeVO.RESPONSES.createBody("gpt-6-luna").get("max_output_tokens"));
        var deepSeek = ChannelEntity.builder().type(DEEPSEEK).baseUrl(DEEPSEEK.getDefaultBaseUrl()).build();
        var explicit = ProxyRequestEntity.builder().model("deepseek-flash").modelTestType(ModelTestTypeVO.RESPONSES)
                .body(ModelTestTypeVO.RESPONSES.createBody("deepseek-flash")).build();
        assertEquals("https://api.deepseek.com/responses", new DeepSeekAdaptor().buildModelTestRequest(deepSeek, explicit).url());
    }

    @Test
    void routesNativeTestsAndKeepsGeminiCredentialsOutOfTheUrl() {
        var claude = ChannelEntity.builder().type(CLAUDE).baseUrl(CLAUDE.getDefaultBaseUrl()).build();
        var messages = new ClaudeAdaptor().buildModelTestRequest(claude, request(CLAUDE, "claude-sonnet-4-5"));
        assertEquals("https://api.anthropic.com/v1/messages", messages.url());
        assertEquals(ModelTestResult.MESSAGES, messages.expected());
        var gemini = ChannelEntity.builder().type(GEMINI).baseUrl(GEMINI.getDefaultBaseUrl())
                .apiKey(UUID.randomUUID().toString()).build();
        var adaptor = new GeminiAdaptor();
        var text = request(GEMINI, "gemini-2.5-flash");
        var test = adaptor.buildModelTestRequest(gemini, text);
        assertEquals(GEMINI.getDefaultBaseUrl() + "/models/gemini-2.5-flash:generateContent", test.url());
        var builder = new Request.Builder().url(test.url());
        adaptor.customizeRequest(gemini, text, builder);
        assertEquals(gemini.getApiKey(), builder.build().header("x-goog-api-key"));
        assertTrue(adaptor.buildModelTestRequest(gemini, request(GEMINI, "gemini-embedding-001"))
                .url().endsWith(":embedContent"));
    }

    @Test
    void rejectsMalformedResultContentAcrossHttpSuccessEnvelopes() {
        for (var expected : ModelTestResult.values()) {
            for (String empty : List.of("", "{}", "[]", "<html>", "{\"data\":[{}],\"output\":[{}],\"choices\":[{}],\"results\":[{}]}")) {
                assertFalse(expected.matches(empty));
            }
        }
        assertFalse(ModelTestResult.RESPONSES.matches("{\"output\":[{\"type\":\"reasoning\"}]}"));
        assertFalse(ModelTestResult.CHAT.matches("{\"choices\":[{\"message\":{\"content\":null}}]}"));
        assertFalse(ModelTestResult.EMBEDDINGS.matches("{\"data\":[{\"embedding\":[null]}]}"));
        assertFalse(ModelTestResult.MODERATION.matches("{\"results\":[{\"flagged\":\"false\"}]}"));
    }
}
