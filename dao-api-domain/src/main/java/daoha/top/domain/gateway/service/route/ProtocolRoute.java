package daoha.top.domain.gateway.service.route;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.alibaba.fastjson.serializer.SerializerFeature;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.channel.model.valobj.ChannelTypeVO;
import daoha.top.domain.gateway.model.entity.ProxyRequestEntity;
import daoha.top.domain.gateway.model.valobj.GatewayEndpoint;
import daoha.top.domain.protocol.service.protocol.AnthropicConverter;

import java.util.Map;

/** Resolve the wire protocol per authorized candidate, after model selection, before any reservation. */
record ProtocolRoute(ProxyRequestEntity wire, boolean convertMessages, String adjustments) {
    static boolean supports(ProxyRequestEntity request, ChannelEntity channel) {
        if (request.getModelTestType() != null) return true;
        var type = channel.getType();
        return switch (endpoint(request)) {
            case MESSAGES -> type != ChannelTypeVO.GEMINI;
            case CHAT -> type != ChannelTypeVO.CLAUDE && type != ChannelTypeVO.GEMINI;
            case RESPONSES -> type == ChannelTypeVO.OPENAI || officialDeepSeek(channel);
            case COMPLETIONS, EMBEDDINGS, IMAGES, MODERATIONS -> type == ChannelTypeVO.OPENAI;
        };
    }

    static GatewayEndpoint endpoint(ProxyRequestEntity request) {
        if (request.getEndpoint() != null) return request.getEndpoint();
        if ("anthropic".equals(request.getProtocolType())) return GatewayEndpoint.MESSAGES;
        if ("responses".equals(request.getProtocolType())) return GatewayEndpoint.RESPONSES;
        return GatewayEndpoint.CHAT;
    }

    private static boolean officialDeepSeek(ChannelEntity channel) {
        return channel.getType() == ChannelTypeVO.DEEPSEEK && channel.getBaseUrl() != null
                && channel.getBaseUrl().matches("(?i)https://api[.]deepseek[.]com(?::443)?(?:/v1)?/?");
    }

    static ProtocolRoute prepare(ProxyRequestEntity request, ChannelEntity channel, String model) {
        var endpoint = endpoint(request);
        boolean messages = endpoint == GatewayEndpoint.MESSAGES;
        boolean convert = messages && channel.getType() != ChannelTypeVO.CLAUDE && !officialDeepSeek(channel);
        ProxyRequestEntity source = request;
        if (convert) {
            if (!(request.getBody() instanceof Map<?, ?> input)) throw new IllegalArgumentException("messages");
            JSONObject body = new JSONObject(true);
            input.forEach((key, value) -> body.put((String) key, value));
            body.put("stream", request.isStream());
            source = request.toBuilder().body(AnthropicConverter.toChat(body)).protocolType("openai")
                    .endpoint(GatewayEndpoint.CHAT).headers(Map.of()).build();
        }
        var prepared = OpenAIRequestCompatibility.prepare(source, channel, model);
        var wire = prepared.request();
        if (wire.getEndpoint() == null) wire.setEndpoint(endpoint);
        String changes = prepared.adjustments();
        if (messages) {
            String mode = convert ? "Messages -> Chat -> Messages" : "Messages (native)";
            changes = changes == null ? mode : mode + ", " + changes;
        }
        return new ProtocolRoute(wire, convert, changes);
    }

    String clientBody(String raw, String model) {
        if (!convertMessages) return raw;
        return JSON.toJSONString(AnthropicConverter.fromChat(JSON.parseObject(raw), model),
                SerializerFeature.WriteMapNullValue);
    }
}
