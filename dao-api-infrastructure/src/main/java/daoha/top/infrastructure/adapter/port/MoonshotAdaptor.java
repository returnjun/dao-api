package daoha.top.infrastructure.adapter.port;

import org.springframework.stereotype.Component;

import okhttp3.Request;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.gateway.model.entity.ProxyRequestEntity;
/**
 * @author daohaha
 */

@Component
public class MoonshotAdaptor extends BaseHttpAdaptor {

    @Override
    public String getType() {
        return "moonshot";
    }

    @Override
    protected String buildUrl(ChannelEntity channel, ProxyRequestEntity request) {
        return channel.getBaseUrl() + "/chat/completions";
    }

    @Override
    protected void customizeRequest(ChannelEntity channel, ProxyRequestEntity request, Request.Builder builder) {
        // No special customization for Moonshot
    }
}
