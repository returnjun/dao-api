package daoha.top.infrastructure.adapter.port;

import org.springframework.stereotype.Component;

import okhttp3.Request;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.gateway.model.entity.ProxyRequestEntity;
/**
 * @author daohaha
 */

@Component
public class OllamaAdaptor extends BaseHttpAdaptor {

    @Override
    public String getType() {
        return "ollama";
    }

    @Override
    protected String buildUrl(ChannelEntity channel, ProxyRequestEntity request) {
        return channel.getBaseUrl() + "/chat/completions";
    }

    @Override
    protected void customizeRequest(ChannelEntity channel, ProxyRequestEntity request, Request.Builder builder) {
        // Ollama typically doesn't need Authorization header, remove it
        builder.removeHeader("Authorization");
    }
}
