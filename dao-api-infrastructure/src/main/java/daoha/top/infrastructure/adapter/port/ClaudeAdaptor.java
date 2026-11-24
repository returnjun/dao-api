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
        return channel.getBaseUrl() + "/v1/messages";
    }

    @Override
    protected ModelTestRequest buildModelTestRequest(ChannelEntity channel, ProxyRequestEntity request) {
        if (request.getModelTestType() != ModelTestTypeVO.CHAT) {
            return null;
        }
        Map<String, Object> body = ModelTestTypeVO.CHAT.createBody(request.getModel());
        body.put("max_tokens", 16);
        return new ModelTestRequest(buildUrl(channel, request), body, "content");
    }

    @Override
    protected void customizeRequest(ChannelEntity channel, ProxyRequestEntity request, Request.Builder builder) {
        // Remove standard Authorization header, use x-api-key instead
        builder.removeHeader("Authorization");
        builder.addHeader("x-api-key", channel.getApiKey());
        builder.addHeader("anthropic-version", "2023-06-01");
    }
}
