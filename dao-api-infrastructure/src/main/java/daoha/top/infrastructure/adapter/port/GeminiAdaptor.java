package daoha.top.infrastructure.adapter.port;

import org.springframework.stereotype.Component;

import okhttp3.HttpUrl;
import okhttp3.Request;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.gateway.model.entity.ProxyRequestEntity;
import daoha.top.domain.gateway.model.valobj.ModelTestTypeVO;

import java.util.List;
import java.util.Map;
/**
 * @author daohaha
 */

@Component
public class GeminiAdaptor extends BaseHttpAdaptor {

    @Override
    public String getType() {
        return "gemini";
    }

    @Override
    protected String buildUrl(ChannelEntity channel, ProxyRequestEntity request) {
        return channel.getBaseUrl() + "/models/" + request.getModel() + ":generateContent?key=" + channel.getApiKey();
    }

    @Override
    protected ModelTestRequest buildModelTestRequest(ChannelEntity channel, ProxyRequestEntity request) {
        return switch (request.getModelTestType()) {
            case CHAT -> new ModelTestRequest(modelTestUrl(channel, request.getModel(), "generateContent"),
                    Map.of("contents", List.of(textContent(ModelTestTypeVO.CHAT_PROMPT))), "candidates");
            case EMBEDDINGS -> new ModelTestRequest(modelTestUrl(channel, request.getModel(), "embedContent"),
                    Map.of("content", textContent(ModelTestTypeVO.SAMPLE_TEXT)), "embedding.values");
            default -> null;
        };
    }

    private String modelTestUrl(ChannelEntity channel, String model, String operation) {
        return HttpUrl.get(channel.getBaseUrl()).newBuilder()
                .addPathSegment("models")
                .addPathSegment(model + ":" + operation)
                .addQueryParameter("key", channel.getApiKey())
                .build().toString();
    }

    private Map<String, Object> textContent(String text) {
        return Map.of("parts", List.of(Map.of("text", text)));
    }

    @Override
    protected void customizeRequest(ChannelEntity channel, ProxyRequestEntity request, Request.Builder builder) {
        // Gemini uses API key in URL, remove Authorization header
        builder.removeHeader("Authorization");
    }
}
