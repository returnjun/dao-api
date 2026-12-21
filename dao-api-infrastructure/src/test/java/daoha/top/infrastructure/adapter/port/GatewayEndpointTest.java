package daoha.top.infrastructure.adapter.port;

import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.gateway.model.entity.ProxyRequestEntity;
import daoha.top.domain.gateway.model.valobj.GatewayEndpoint;
import daoha.top.domain.gateway.model.valobj.UpstreamHttpException;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;

class GatewayEndpointTest {
    @Test
    void nativeSyncMessagesRequireAnAssistantEnvelope() {
        assertFalse(BaseHttpAdaptor.isMessage("data: [DONE]\n\n"));
        assertFalse(BaseHttpAdaptor.isMessage("{\"choices\":[]}"));
        assertFalse(BaseHttpAdaptor.isMessage("<html>Gateway Error</html>"));
        assertTrue(BaseHttpAdaptor.isMessage("{\"type\":\"message\",\"role\":\"assistant\",\"content\":[]}"));
    }

    @Test
    void openAiJsonEndpointsUseTheirOwnPaths() {
        var channel = ChannelEntity.builder().baseUrl("https://api.openai.com/v1/").build();
        for (String path : new String[]{"/embeddings","/completions","/images/generations","/moderations","/responses","/chat/completions"}) {
            var request = ProxyRequestEntity.builder().endpoint(GatewayEndpoint.fromPath("/v1" + path)).build();
            assertEquals("https://api.openai.com/v1" + path, new OpenAIAdaptor().buildUrl(channel, request));
        }
    }

    @Test
    void nativeMessagesUseExactlyOneVersionPath() {
        var request = ProxyRequestEntity.builder().endpoint(GatewayEndpoint.MESSAGES).build();
        for (String suffix : new String[]{"","/","/v1","/v1/"}) {
            var channel = ChannelEntity.builder().baseUrl("https://api.deepseek.com" + suffix).build();
            assertEquals("https://api.deepseek.com/anthropic/v1/messages", new DeepSeekAdaptor().buildUrl(channel, request));
            channel.setBaseUrl("https://api.anthropic.com" + suffix);
            assertEquals("https://api.anthropic.com/v1/messages", new ClaudeAdaptor().buildUrl(channel, request));
        }
    }

    @Test
    void collectsMultilineSseAndRejectsPartialFailures() throws IOException {
        String data = """
                event: message_start
                data: {"type":"message_start",
                data: "message":{"role":"assistant"}}

                event: message_stop
                data: {"type":"message_stop"}

                """;
        var chunks = new ArrayList<String>();
        BaseHttpAdaptor.readStream(new BufferedReader(new StringReader(data)), null,
                BaseHttpAdaptor.StreamFormat.MESSAGES, chunks::add);
        assertEquals(2, chunks.size());
        assertFalse(chunks.get(0).contains("\n"));
        String failed = """
                event: error
                data: {"type":"error",
                data: "error":{"type":"rate_limit_error"}}

                """;
        var error = assertThrows(UpstreamHttpException.class, () -> BaseHttpAdaptor.readStream(
                new BufferedReader(new StringReader(failed)), null, BaseHttpAdaptor.StreamFormat.MESSAGES, chunks::add));
        assertEquals(429, error.status());
        assertEquals(2, chunks.size());
    }
}
