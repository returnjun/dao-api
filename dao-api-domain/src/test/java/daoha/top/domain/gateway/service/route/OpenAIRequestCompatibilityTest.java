package daoha.top.domain.gateway.service.route;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.channel.model.valobj.ChannelTypeVO;
import daoha.top.domain.gateway.model.entity.ProxyRequestEntity;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class OpenAIRequestCompatibilityTest {
    private static final String BASE = "https://api.openai.com/v1";
    private static final String LUNA = "gpt-6-luna";

    private ChannelEntity channel(String url) {
        return ChannelEntity.builder().type(ChannelTypeVO.OPENAI).baseUrl(url).build();
    }

    private ProxyRequestEntity request(String json) {
        return ProxyRequestEntity.builder().model("alias").protocolType("openai").stream(true)
                .body(JSON.parseObject(json)).build();
    }

    @Test
    void protectsOriginalAndPreservesTheWorkbenchSchemaAndBudget() {
        var source = request("""
                {"messages":[],"max_tokens":16000,"temperature":0,"stream":true,
                 "response_format":{"type":"json_schema","json_schema":{"name":"result","strict":true}},
                 "stream_options":{"include_usage":true}}
                """);
        var official = OpenAIRequestCompatibility.prepare(source, channel(BASE), LUNA);
        JSONObject body = (JSONObject) official.request().getBody();
        assertEquals(16000, body.getIntValue("max_completion_tokens"));
        assertFalse(body.containsKey("max_tokens"));
        assertEquals(0, body.getIntValue("temperature"));
        assertEquals("none", body.get("reasoning_effort"));
        assertTrue(body.getJSONObject("stream_options").getBooleanValue("include_usage"));
        assertTrue(body.getJSONObject("response_format").getJSONObject("json_schema").getBooleanValue("strict"));
        assertEquals("alias", source.getModel());
        assertFalse(((JSONObject)source.getBody()).containsKey("reasoning_effort"));
        for (String url : List.of("https://api.openai.com.example/v1", "https://example.com/v1", "http://api.openai.com/v1")) {
            var next = OpenAIRequestCompatibility.prepare(source, channel(url), LUNA);
            assertNull(next.adjustments());
            assertEquals(16000, ((JSONObject)next.request().getBody()).getIntValue("max_tokens"));
        }
    }

    @Test
    void supportsBothToolDefinitionAndResultWithExplicitIntentTakingPrecedence() {
        for (String json : List.of(
                "{\"messages\":[],\"tools\":[{\"type\":\"function\"}]}",
                "{\"messages\":[{\"role\":\"tool\",\"tool_call_id\":\"call_abc\",\"content\":\"3\"}]}")) {
            var source = request(json);
            var target = OpenAIRequestCompatibility.prepare(source, channel(BASE), LUNA);
            assertEquals("none", ((JSONObject)target.request().getBody()).get("reasoning_effort"));
            ((JSONObject)source.getBody()).put("reasoning_effort", "high");
            assertNull(OpenAIRequestCompatibility.prepare(source, channel(BASE), LUNA).adjustments());
        }
    }

    @Test
    void nativeResponsesAndOtherModelsStayIntact() {
        var source = request("{\"messages\":[],\"max_tokens\":8,\"temperature\":0}");
        assertNull(OpenAIRequestCompatibility.prepare(source, channel(BASE), "gpt-4o").adjustments());
        source.setProtocolType("responses");
        assertNull(OpenAIRequestCompatibility.prepare(source, channel(BASE), LUNA).adjustments());
        var plain = request("{\"messages\":[],\"max_completion_tokens\":42}");
        assertNull(OpenAIRequestCompatibility.prepare(plain, channel(BASE), LUNA).adjustments());
    }

    @Test
    void onlyTransientErrorsBeforeOutputAreEligibleForFailover() {
        for (int status : List.of(400,401,403,404,422)) assertFalse(PlanExecutor.retryable(status, false));
        for (int status : List.of(0,408,429,500,502,503,504)) {
            assertTrue(PlanExecutor.retryable(status,false));
            assertFalse(PlanExecutor.retryable(status,true));
        }
    }
}
