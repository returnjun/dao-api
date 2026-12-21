package daoha.top.infrastructure.adapter.port;

import org.springframework.stereotype.Component;

import okhttp3.Request;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.gateway.model.entity.ProxyRequestEntity;
import daoha.top.domain.gateway.model.valobj.ModelTestTypeVO;
import daoha.top.domain.protocol.model.valobj.ProtocolFormatVO;

import java.util.LinkedHashMap;
import java.util.Map;
/**
 * @author daohaha
 */

@Component
public class OpenAIAdaptor extends BaseHttpAdaptor {

    @Override
    public String getType() {
        return "openai";
    }

    @Override
    protected String endpoint(ChannelEntity channel, String path) {
        // 与目录发现一致。只为官方的根地址补前缀，兼容站点可能直接使用根路径。
        if (channel.getBaseUrl().matches("(?i)https://api[.]openai[.]com(?::443)?/?")) {
            return super.endpoint(channel, "/v1" + path);
        }
        return super.endpoint(channel, path);
    }

    @Override
    protected ModelTestRequest buildModelTestRequest(ChannelEntity channel, ProxyRequestEntity request) {
        var test = super.buildModelTestRequest(channel, request);
        if (request.getModelTestType() != ModelTestTypeVO.CHAT
                || !channel.getBaseUrl().matches("(?i)https://api[.]openai[.]com(?::443)?(?:/v1)?/?")
                || !(test.body() instanceof Map<?, ?> params) || !params.containsKey("max_tokens")) return test;
        Map<String, Object> body = new LinkedHashMap<>();
        params.forEach((k,v) -> body.put((String) k, v));
        body.put("max_completion_tokens", body.remove("max_tokens"));
        return new ModelTestRequest(test.url(), body, test.expected());
    }

    @Override
    protected String buildUrl(ChannelEntity channel, ProxyRequestEntity request) {
        if (request.getEndpoint() != null) return endpoint(channel, request.getEndpoint().suffix());
        boolean responses = ProtocolFormatVO.RESPONSES.getValue().equals(request.getProtocolType());
        return endpoint(channel, responses ? "/responses" : "/chat/completions");
    }

    @Override
    protected void customizeRequest(ChannelEntity channel, ProxyRequestEntity request, Request.Builder builder) {
        // No special customization for OpenAI
    }
}
