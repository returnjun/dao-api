package daoha.top.domain.gateway.service.route;

import com.alibaba.fastjson.JSONObject;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.channel.model.valobj.ChannelTypeVO;
import daoha.top.domain.gateway.model.entity.ProxyRequestEntity;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Prepare a separate wire envelope per channel. Never mutate the audited request or the next route. */
public final class OpenAIRequestCompatibility {
    private OpenAIRequestCompatibility() {}

    public record Prepared(ProxyRequestEntity request, String adjustments) {}

    public static Prepared prepare(ProxyRequestEntity source, ChannelEntity channel, String upstreamModel) {
        String target = upstreamModel == null ? source.getModel() : upstreamModel;
        ProxyRequestEntity request = source.toBuilder().model(target).upstreamRequestId(null).build();
        if (!(source.getBody() instanceof Map<?, ?> input)) return new Prepared(request, null);

        JSONObject body = new JSONObject(new LinkedHashMap<>());
        input.forEach((k, v) -> body.put((String) k, v));
        body.put("model", target);
        request.setBody(body);
        List<String> changes = new ArrayList<>();
        if (officialLunaChat(channel, request, body)) {
            // The budget quote has already capped the caller's output limit. Preserve its exact value.
            if (body.get("max_tokens") != null && body.get("max_completion_tokens") == null) {
                body.put("max_completion_tokens", body.remove("max_tokens"));
                changes.add("max_tokens->max_completion_tokens");
            }
            // Explicit effort always wins. Luna Chat needs none for tools and non-default sampling.
            // Keep the client's JSON grammar, messages, tool arguments and temperature intact.
            if (body.get("reasoning_effort") == null && (usesTools(body) || nonDefaultTemperature(body))) {
                body.put("reasoning_effort", "none");
                changes.add("reasoning_effort=none");
            }
        }
        return new Prepared(request, changes.isEmpty() ? null : String.join(", ", changes));
    }

    private static boolean officialLunaChat(ChannelEntity channel, ProxyRequestEntity request, JSONObject body) {
        String base = channel.getBaseUrl();
        return channel.getType() == ChannelTypeVO.OPENAI && base != null
                && base.matches("(?i)https://api[.]openai[.]com(?::443)?/v1/?")
                && "gpt-6-luna".equals(request.getModel())
                && "openai".equals(request.getProtocolType()) && body.get("messages") instanceof List<?>;
    }

    private static boolean nonDefaultTemperature(JSONObject body) {
        return body.get("temperature") instanceof Number t && t.doubleValue() != 1.0d;
    }

    private static boolean usesTools(JSONObject body) {
        if (body.get("tools") instanceof Collection<?> tools && !tools.isEmpty()) return true;
        if (body.get("messages") instanceof List<?> messages) {
            for (Object message : messages) {
                if (message instanceof Map<?, ?> fields
                        && ("tool".equals(fields.get("role")) || fields.get("tool_calls") != null)) return true;
            }
        }
        return false;
    }
}
