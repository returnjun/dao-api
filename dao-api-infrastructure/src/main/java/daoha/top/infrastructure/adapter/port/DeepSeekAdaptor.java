package daoha.top.infrastructure.adapter.port;

import org.springframework.stereotype.Component;

import okhttp3.Request;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.gateway.model.entity.ProxyRequestEntity;
import daoha.top.domain.gateway.model.valobj.GatewayEndpoint;
import daoha.top.domain.gateway.model.valobj.ModelTestTypeVO;
/**
 * @author daohaha
 */

@Component
public class DeepSeekAdaptor extends BaseHttpAdaptor {

    @Override
    public String getType() {
        return "deepseek";
    }

    @Override
    protected ModelTestRequest buildModelTestRequest(ChannelEntity channel, ProxyRequestEntity request) {
        if (request.getModelTestType() == ModelTestTypeVO.RESPONSES
                && channel.getBaseUrl().matches("(?i)https://api[.]deepseek[.]com(?::443)?(?:/v1)?/?")) {
            var wire = request.toBuilder().endpoint(GatewayEndpoint.RESPONSES).build();
            return new ModelTestRequest(buildUrl(channel, wire), wire.getBody(), ModelTestResult.RESPONSES);
        }
        return super.buildModelTestRequest(channel, request);
    }

    @Override
    protected String buildUrl(ChannelEntity channel, ProxyRequestEntity request) {
        // Only the exact official host can get a native Messages/Responses request (see ProtocolRoute).
        if (request.getEndpoint() == GatewayEndpoint.MESSAGES) {
            return channel.getBaseUrl().replaceFirst("(?:/v1)?/?$", "") + "/anthropic/v1/messages";
        }
        if (request.getEndpoint() == GatewayEndpoint.RESPONSES) {
            return channel.getBaseUrl().replaceFirst("(?:/v1)?/?$", "") + "/responses";
        }
        return endpoint(channel, "/chat/completions");
    }

    @Override
    protected void customizeRequest(ChannelEntity channel, ProxyRequestEntity request, Request.Builder builder) {
        if (request.getEndpoint() == GatewayEndpoint.MESSAGES) {
            ClaudeAdaptor.messagesHeaders(channel, request, builder);
        }
        // No special customization for DeepSeek
    }
}
