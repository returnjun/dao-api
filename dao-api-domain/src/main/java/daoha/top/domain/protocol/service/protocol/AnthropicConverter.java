package daoha.top.domain.protocol.service.protocol;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.alibaba.fastjson.parser.Feature;
import com.alibaba.fastjson.serializer.SerializerFeature;
import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.StreamReadFeature;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Messages 与 Chat Completions 间的显式转换。仅在上游使用 Chat 时调用。 */
public class AnthropicConverter {
    private static final JsonFactory ARGUMENTS = JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();
    private static final Set<String> IMAGE_TYPES = Set.of("image/jpeg", "image/png", "image/gif", "image/webp");
    private static final Set<String> REQUEST_FIELDS = Set.of("model", "messages", "system", "max_tokens", "stream",
            "temperature", "top_p", "stop_sequences", "tools", "tool_choice", "metadata", "cache_control", "thinking");

    public static String anthropicToOpenai(String body) {
        JSONObject input = parse(body, "messages");
        input.putIfAbsent("max_tokens", 4096);
        return encode(toChat(input));
    }

    public static String openaiToAnthropic(String openaiResponse, String model) {
        return encode(fromChat(parse(openaiResponse, "choices"), model));
    }

    /** 不修改客户端请求。metadata、缓存提示、鉴权信息均不跨供应商转发。 */
    public static JSONObject toChat(JSONObject input) {
        if (input == null) throw invalid("messages");
        if (input.get("thinking") != null &&
                !"disabled".equals(object(input.get("thinking"), "thinking").get("type"))) throw invalid("thinking");
        for (String field : input.keySet()) {
            if (!REQUEST_FIELDS.contains(field) && input.get(field) != null) {
                // 扩展字段名也可能含用户数据，错误只返回已知参数。
                throw invalid(switch (field) {
                    case "top_k", "output_config", "output_format", "mcp_servers", "context_management",
                         "container", "service_tier" -> field;
                    default -> "request";
                });
            }
        }
        JSONObject result = new JSONObject(true);
        result.put("model", required(input, "model"));
        result.put("max_tokens", limit(input.get("max_tokens")));
        boolean stream = flag(input, "stream");
        result.put("stream", stream);
        if (stream) result.put("stream_options", Map.of("include_usage", true));
        for (String field : List.of("temperature", "top_p")) {
            if (input.get(field) == null) continue;
            if (!(input.get(field) instanceof Number)) throw invalid(field);
            result.put(field, input.get(field));
        }
        if (input.get("stop_sequences") != null) {
            List<?> sequences = array(input.get("stop_sequences"), "stop_sequences");
            if (sequences.size() > 4 || sequences.stream().anyMatch(s -> !(s instanceof String t) || t.isEmpty()))
                throw invalid("stop_sequences");
            if (!sequences.isEmpty()) result.put("stop", sequences);
        }
        result.put("messages", messages(input));
        tools(input, result);
        return result;
    }

    private static JSONArray messages(JSONObject input) {
        JSONArray result = new JSONArray();
        if (input.get("system") != null) {
            String system = text(input.get("system"), "system");
            if (!system.isEmpty()) result.add(Map.of("role", "system", "content", system));
        }
        List<?> turns = array(input.get("messages"), "messages");
        if (turns.isEmpty()) throw invalid("messages");
        Set<String> pending = new HashSet<>();
        for (Object turn : turns) {
            JSONObject message = object(turn, "messages");
            String role = required(message, "role");
            boolean user = "user".equals(role);
            if (!user && (!"assistant".equals(role) || !pending.isEmpty())) throw invalid("messages");
            Object content = message.get("content");
            if (content instanceof String plain) {
                if (!pending.isEmpty()) throw invalid("messages");
                result.add(Map.of("role", role, "content", plain));
                continue;
            }

            List<?> blocks = array(content, "messages");
            if (blocks.isEmpty()) throw invalid("messages");
            JSONArray parts = new JSONArray();
            JSONArray calls = new JSONArray();
            boolean hasImage = false;
            for (Object item : blocks) {
                JSONObject block = object(item, "messages");
                switch (required(block, "type")) {
                    case "text" -> parts.add(Map.of("type", "text", "text", string(block.get("text"), "messages")));
                    case "image" -> {
                        if (!user) throw invalid("messages");
                        hasImage = true;
                        parts.add(Map.of("type", "image_url", "image_url", Map.of("url", image(block))));
                    }
                    case "tool_use" -> {
                        String id = required(block, "id");
                        if (user || !pending.add(id)) throw invalid("messages");
                        JSONObject args = object(block.get("input"), "messages");
                        calls.add(Map.of("type", "function", "id", id,
                                "function", Map.of("name", required(block, "name"), "arguments", encode(args))));
                    }
                    case "tool_result" -> {
                        String id = required(block, "tool_use_id");
                        if (!user || !pending.remove(id)) throw invalid("messages");
                        String value = block.get("content") == null ? "" : text(block.get("content"), "messages");
                        if (flag(block, "is_error")) value = encode(Map.of("is_error", true, "content", value));
                        // Chat 要求工具结果紧跟对应的助手调用，用户附言必须放在所有结果之后。
                        result.add(Map.of("role", "tool", "tool_call_id", id, "content", value));
                    }
                    default -> throw invalid("messages");
                }
            }
            if (user && !pending.isEmpty()) throw invalid("messages");
            if (!parts.isEmpty() || !calls.isEmpty()) {
                JSONObject out = new JSONObject(true);
                out.put("role", role);
                if (!parts.isEmpty()) out.put("content", hasImage ? parts : text(parts, "messages"));
                if (!calls.isEmpty()) out.put("tool_calls", calls);
                result.add(out);
            }
        }
        if (!pending.isEmpty()) throw invalid("messages");
        return result;
    }

    private static String text(Object content, String field) {
        if (content instanceof String plain) return plain;
        StringBuilder combined = new StringBuilder();
        for (Object item : array(content, field)) {
            JSONObject block = object(item, field);
            if (!"text".equals(block.get("type"))) throw invalid(field);
            combined.append(string(block.get("text"), field));
        }
        return combined.toString();
    }

    /** 仅转换格式，不从网关发起图片下载。 */
    private static String image(JSONObject block) {
        JSONObject source = object(block.get("source"), "messages");
        if ("base64".equals(source.get("type"))) {
            String media = required(source, "media_type");
            if (!IMAGE_TYPES.contains(media)) throw invalid("messages");
            return "data:" + media + ";base64," + required(source, "data");
        }
        if ("url".equals(source.get("type"))) {
            String value = required(source, "url");
            try {
                URI uri = URI.create(value);
                if (uri.getHost() != null && uri.getRawUserInfo() == null &&
                        ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme())))
                    return value;
            } catch (IllegalArgumentException ignored) {
                // URI 异常可能包含请求正文。
            }
        }
        throw invalid("messages");
    }

    private static void tools(JSONObject input, JSONObject result) {
        Set<String> names = new HashSet<>();
        JSONArray tools = new JSONArray();
        if (input.get("tools") != null) {
            for (Object item : array(input.get("tools"), "tools")) {
                JSONObject tool = object(item, "tools");
                if (tool.get("type") != null && !"custom".equals(tool.get("type"))) throw invalid("tools");
                String name = required(tool, "name");
                if (!names.add(name)) throw invalid("tools");
                JSONObject schema = object(tool.get("input_schema"), "tools");
                if (!"object".equals(schema.get("type"))) throw invalid("tools");
                JSONObject fn = new JSONObject(true);
                fn.put("name", name);
                fn.put("parameters", schema);
                if (tool.get("description") != null) fn.put("description", string(tool.get("description"), "tools"));
                if (tool.get("strict") != null) fn.put("strict", flag(tool, "strict"));
                tools.add(Map.of("type", "function", "function", fn));
            }
        }
        if (!tools.isEmpty()) result.put("tools", tools);
        if (input.get("tool_choice") == null) return;
        JSONObject choice = object(input.get("tool_choice"), "tool_choice");
        String type = required(choice, "type");
        if (tools.isEmpty() && "none".equals(type)) return;
        if (tools.isEmpty()) throw invalid("tool_choice");
        result.put("tool_choice", switch (type) {
            case "auto", "none" -> type;
            case "any" -> "required";
            case "tool" -> {
                String name = required(choice, "name");
                if (!names.contains(name)) throw invalid("tool_choice");
                yield Map.of("type", "function", "function", Map.of("name", name));
            }
            default -> throw invalid("tool_choice");
        });
        if (choice.get("disable_parallel_tool_use") != null) {
            result.put("parallel_tool_calls", !flag(choice, "disable_parallel_tool_use"));
        }
    }

    /** 普通响应保留客户端可见的模型名，避免暴露渠道映射。 */
    public static JSONObject fromChat(JSONObject reply, String clientModel) {
        if (reply == null || reply.get("error") != null) throw invalid("choices");
        List<?> choices = array(reply.get("choices"), "choices");
        if (choices.size() != 1) throw invalid("choices");
        JSONObject choice = object(choices.get(0), "choices");
        JSONObject message = object(choice.get("message"), "message");
        String finish = required(choice, "finish_reason");
        boolean refused = message.get("refusal") instanceof String refusal && !refusal.isBlank();
        Object content = message.get("content");
        String value = content == null ? "" : text(content, "message");
        if (value.isEmpty() && refused) value = message.getString("refusal");

        List<?> calls = message.get("tool_calls") == null ? List.of() : array(message.get("tool_calls"), "tool_calls");
        if (calls.isEmpty() && message.get("function_call") != null) {
            calls = List.of(Map.of("id", randomId("toolu_"), "function", message.get("function_call")));
        }
        String reason = stopReason(finish, !calls.isEmpty(), refused);
        JSONArray blocks = new JSONArray();
        if (!value.isEmpty()) blocks.add(Map.of("type", "text", "text", value));
        // 被截断或拒绝的调用不应变成可以执行的 tool_use。
        if ("tool_use".equals(reason)) {
            Set<String> ids = new HashSet<>();
            for (Object item : calls) {
                JSONObject call = object(item, "tool_calls");
                String id = required(call, "id");
                if (!ids.add(id) || call.get("type") != null && !"function".equals(call.get("type"))) throw invalid("tool_calls");
                JSONObject fn = object(call.get("function"), "tool_calls");
                blocks.add(Map.of("type", "tool_use", "id", id, "name", required(fn, "name"),
                        "input", toolInput(required(fn, "arguments"))));
            }
        }
        if (blocks.isEmpty() && "end_turn".equals(reason) && content == null) throw invalid("message");
        if (blocks.isEmpty()) blocks.add(Map.of("type", "text", "text", ""));

        JSONObject out = new JSONObject(true);
        out.put("id", reply.get("id") instanceof String id && !id.isBlank() ? id : randomId("msg_"));
        out.put("type", "message");
        out.put("role", "assistant");
        out.put("model", clientModel);
        out.put("content", blocks);
        out.put("stop_reason", reason);
        out.put("stop_sequence", null);
        JSONObject usage = reply.get("usage") == null ? new JSONObject() : object(reply.get("usage"), "usage");
        out.put("usage", Map.of("input_tokens", count(usage, "prompt_tokens", "input_tokens"),
                "output_tokens", count(usage, "completion_tokens", "output_tokens")));
        return out;
    }

    public static String stopReason(String finish, boolean hasTools, boolean refused) {
        if (refused) return "refusal";
        if (finish == null) throw invalid("finish_reason");
        return switch (finish) {
            case "length" -> "max_tokens";
            case "content_filter", "refusal" -> "refusal";
            case "stop" -> hasTools ? "tool_use" : "end_turn";
            case "tool_calls", "function_call" -> {
                if (!hasTools) throw invalid("tool_calls");
                yield "tool_use";
            }
            default -> throw invalid("finish_reason");
        };
    }

    /** 将完整的函数参数转换为对象。严格校验，避免把错误的调用当作无参调用执行。 */
    public static JSONObject toolInput(String arguments) {
        if (arguments == null || arguments.isBlank()) throw invalid("arguments");
        try (JsonParser parser = ARGUMENTS.createParser(arguments)) {
            if (parser.nextToken() != JsonToken.START_OBJECT) throw invalid("arguments");
            parser.skipChildren();
            if (parser.nextToken() != null) throw invalid("arguments");
            return parse(arguments, "arguments");
        } catch (IOException | RuntimeException ignored) {
            throw invalid("arguments");
        }
    }

    private static long count(JSONObject usage, String key, String alternate) {
        Object value = usage.getOrDefault(key, usage.get(alternate));
        if (value == null) return 0;
        if (value instanceof Number number) {
            try {
                long count = new BigDecimal(number.toString()).longValueExact();
                if (count >= 0) return count;
            } catch (ArithmeticException ignored) {
                // 不把非法供应商数字写入异常。
            }
        }
        throw invalid("usage");
    }

    private static int limit(Object value) {
        if (value instanceof Number n) {
            try {
                int limit = new BigDecimal(n.toString()).intValueExact();
                if (limit > 0) return limit;
            } catch (ArithmeticException ignored) {
                // 不接受小数、溢出和负值。
            }
        }
        throw invalid("max_tokens");
    }

    private static JSONObject parse(String data, String field) {
        try {
            JSONObject parsed = JSON.parseObject(data, Feature.DisableSpecialKeyDetect);
            if (parsed != null) return parsed;
        } catch (RuntimeException ignored) {
            // 不暴露解析错误中的输入片段。
        }
        throw invalid(field);
    }

    private static String encode(Object value) {
        return JSON.toJSONString(value, SerializerFeature.WriteMapNullValue);
    }

    private static String randomId(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "");
    }

    private static boolean flag(JSONObject source, String field) {
        if (source.get(field) == null) return false;
        if (source.get(field) instanceof Boolean value) return value;
        throw invalid(field);
    }

    private static String required(JSONObject source, String key) {
        String value = string(source.get(key), key);
        if (value.isBlank()) throw invalid(key);
        return value;
    }

    private static String string(Object value, String field) {
        if (value instanceof String s) return s;
        throw invalid(field);
    }

    @SuppressWarnings("unchecked")
    private static JSONObject object(Object value, String field) {
        if (value instanceof JSONObject obj) return obj;
        if (value instanceof Map<?, ?> map) return new JSONObject((Map<String, Object>) map);
        throw invalid(field);
    }

    private static List<?> array(Object value, String field) {
        if (value instanceof List<?> list) return list;
        throw invalid(field);
    }

    private static IllegalArgumentException invalid(String field) {
        return new IllegalArgumentException(field);
    }
}
