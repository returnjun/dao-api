package daoha.top.infrastructure.adapter.port;

import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.gateway.model.entity.ProxyRequestEntity;
import daoha.top.domain.gateway.model.valobj.ModelTestTypeVO;
import daoha.top.domain.protocol.model.valobj.ProtocolFormatVO;
import daoha.top.domain.protocol.service.protocol.ProtocolDetector;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class OpenAIAdaptorTest {
    private final OpenAIAdaptor adaptor = new OpenAIAdaptor();
    private final ChannelEntity channel = ChannelEntity.builder().baseUrl("https://api.openai.com/v1/").build();

    @Test
    void forwardsRealAndTestResponsesToTheSameEndpoint() {
        var protocol = ProtocolDetector.detect("/v1/responses", Map.of("x-api-key", "key"), "{}");
        var request = ProxyRequestEntity.builder().protocolType(protocol.getValue()).build();
        assertEquals("https://api.openai.com/v1/responses", adaptor.buildUrl(channel, request));
        request.setStream(true);
        assertEquals("https://api.openai.com/v1/responses", adaptor.buildUrl(channel, request));
        request.setModelTestType(ModelTestTypeVO.RESPONSES);
        assertEquals(adaptor.buildUrl(channel, request), adaptor.buildModelTestRequest(channel, request).url());
    }

    @Test
    void inputFieldDoesNotSwitchOtherEndpointsToResponses() {
        String body = "{\"input\":\"text\"}";
        var protocol = ProtocolDetector.detect("/v1/chat/completions", Map.of(), body);
        var request = ProxyRequestEntity.builder().protocolType(protocol.getValue()).build();
        assertEquals("https://api.openai.com/v1/chat/completions", adaptor.buildUrl(channel, request));
        assertEquals(ProtocolFormatVO.OPENAI, ProtocolDetector.detect("/v1/embeddings", Map.of(), body));
    }

    @Test
    void readTimeoutIsScopedToTheChannel() {
        var original = adaptor.clientFor(channel);
        channel.setConfig(Map.of("readTimeoutSeconds", 120));
        var configured = adaptor.clientFor(channel);
        assertEquals(120_000, configured.readTimeoutMillis());
        assertSame(original.connectionPool(), configured.connectionPool());
        assertEquals(300_000, original.readTimeoutMillis());
    }
}
