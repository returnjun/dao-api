package daoha.top.domain.gateway.service.route;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.channel.model.valobj.ChannelTypeVO;
import daoha.top.domain.gateway.model.entity.ProxyRequestEntity;
import daoha.top.domain.gateway.model.valobj.GatewayEndpoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ProtocolRouteTest {
    private final ProxyRequestEntity messages = ProxyRequestEntity.builder()
            .model("alias").protocolType("anthropic").stream(true).endpoint(GatewayEndpoint.MESSAGES)
            .body(JSON.parseObject("""
                {"model":"alias","max_tokens":42,"temperature":0,
                 "system":"Be concise","messages":[{"role":"user","content":"Hi"}]}
                """)).build();

    @Test
    void convertsEachAttemptFromTheOriginalEnvelopeBeforeLunaOptions() {
        var openAI = ChannelEntity.builder().type(ChannelTypeVO.OPENAI).baseUrl("https://api.openai.com/v1").build();
        var chat = ProtocolRoute.prepare(messages, openAI, "gpt-6-luna");
        assertTrue(chat.convertMessages());
        assertEquals(GatewayEndpoint.CHAT, chat.wire().getEndpoint());
        JSONObject body = (JSONObject)chat.wire().getBody();
        assertEquals(42, body.getIntValue("max_completion_tokens"));
        assertEquals("none", body.getString("reasoning_effort"));
        assertTrue(body.getJSONObject("stream_options").getBooleanValue("include_usage"));
        assertEquals(2, body.getJSONArray("messages").size());

        var deepSeek = ChannelEntity.builder().type(ChannelTypeVO.DEEPSEEK).baseUrl("https://api.deepseek.com/v1/").build();
        var nativeRequest = ProtocolRoute.prepare(messages, deepSeek, "deepseek-flash");
        assertFalse(nativeRequest.convertMessages());
        assertEquals(GatewayEndpoint.MESSAGES, nativeRequest.wire().getEndpoint());
        JSONObject original = (JSONObject)nativeRequest.wire().getBody();
        assertEquals("Be concise", original.getString("system"));
        assertEquals(42, original.getIntValue("max_tokens"));
        assertEquals("alias", ((JSONObject)messages.getBody()).getString("model"));
        assertFalse(original.containsKey("reasoning_effort"));
    }

    @Test
    void neverSelectsNativeDeepSeekByUntrustedHostnameSuffix() {
        var other = ChannelEntity.builder().type(ChannelTypeVO.DEEPSEEK).baseUrl("https://api.deepseek.com.example").build();
        assertTrue(ProtocolRoute.prepare(messages, other, "alias").convertMessages());
        assertFalse(ProtocolRoute.supports(messages.toBuilder().endpoint(GatewayEndpoint.RESPONSES).build(), other));
        assertFalse(ProtocolRoute.supports(messages.toBuilder().endpoint(GatewayEndpoint.EMBEDDINGS).build(), other));
        assertThrows(IllegalArgumentException.class, () -> GatewayEndpoint.fromPath("/v1/embeddings/../../models"));
    }
}
