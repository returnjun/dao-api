package daoha.top.infrastructure.adapter.port;

import org.springframework.stereotype.Component;

import okhttp3.Request;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.gateway.model.entity.ProxyRequestEntity;
import daoha.top.domain.gateway.model.valobj.ModelTestTypeVO;

import java.util.Map;
/**
 * @author daohaha
 */

@Component
public class ClaudeAdaptor extends BaseHttpAdaptor {

    @Override
    public String getType() {
        return "claude";
    }

    @Override
    protected String buildUrl(ChannelEntity channel, ProxyRequestEntity request) {
        String base = channel.getBaseUrl().replaceFirst("/+$", "");
        return base + (base.endsWith("/v1") ? "/messages" : "/v1/messages");
    }

    @Override
    protected ModelTestRequest buildModelTestRequest(ChannelEntity channel, ProxyRequestEntity request) {
        if (request.getModelTestType() != ModelTestTypeVO.CHAT) {
            return null;
        }
        Map<String, Object> body = ModelTestTypeVO.CHAT.createBody(request.getModel());
        body.put("max_tokens", 16);
        return new ModelTestRequest(buildUrl(channel, request), body, ModelTestResult.MESSAGES);
    }

    @Override
    protected void customizeRequest(ChannelEntity channel, ProxyRequestEntity request, Request.Builder builder) {
        messagesHeaders(channel, request, builder);
    }

    static void messagesHeaders(ChannelEntity channel, ProxyRequestEntity request, Request.Builder builder) {
        builder.removeHeader("Authorization");
        builder.header("x-api-key", channel.getApiKey());
        Map<String, String> headers = request.getHeaders() == null ? Map.of() : request.getHeaders();
        builder.header("anthropic-version", headers.getOrDefault("anthropic-version", "2023-06-01"));
        if (headers.containsKey("anthropic-beta")) builder.header("anthropic-beta", headers.get("anthropic-beta"));
    }
}
