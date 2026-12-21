package daoha.top.cases.security;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;

/** 同一逻辑字段的分片连续扫描，不混合不同回复、思考内容或工具调用。缓冲区仅驻留本次请求。 */
public final class StreamAuditBuffer {
    private static final int LIMIT = 65536;
    private static final int MAX_FIELDS = 256;
    private record Field(String type, int output, int part) {}
    private final Map<Field, StringBuilder> fields = new LinkedHashMap<>();
    private int length;
    private boolean partial;

    public void accept(String chunk) {
        if (chunk == null || "[DONE]".equals(chunk)) return;
        try {
            JSONObject frame = JSON.parseObject(chunk);
            if (frame.get("choices") instanceof Iterable<?> choices) {
                int position = 0;
                for (Object item : choices) {
                    if (!(item instanceof JSONObject choice)) continue;
                    int output = index(choice, "index", position++);
                    add("text", output, 0, choice.get("text"));
                    if (choice.get("delta") instanceof JSONObject delta) {
                        add("reasoning", output, 0, delta.get("reasoning_content"));
                        add("content", output, 0, delta.get("content"));
                        if (delta.get("function_call") instanceof JSONObject fn) {
                            add("function", output, 0, fn.get("arguments"));
                        }
                        if (delta.get("tool_calls") instanceof Iterable<?> calls) {
                            int tool = 0;
                            for (Object value : calls) {
                                if (value instanceof JSONObject call && call.get("function") instanceof JSONObject fn) {
                                    add("tool", output, index(call, "index", tool++), fn.get("arguments"));
                                }
                            }
                        }
                    }
                }
            } else if (frame.get("delta") instanceof JSONObject delta) {
                int output = index(frame, "index", 0);
                add("text", output, 0, delta.get("text"));
                add("thinking", output, 0, delta.get("thinking"));
                add("partial_json", output, 0, delta.get("partial_json"));
            } else if (frame.get("delta") instanceof String delta) {
                String type = frame.get("type") instanceof String name ? name : "delta";
                add(type, index(frame, "output_index", 0),
                        index(frame, "content_index", index(frame, "summary_index", 0)), delta);
            } else if (fields.isEmpty() && frame.get("response") instanceof JSONObject response
                    && response.get("output") instanceof java.util.List<?> output && !output.isEmpty()) {
                // 完成帧有输出但缺少文本增量。不要把空的 response.created 误报成扫描不完整。
                partial = true;
            }
        } catch (RuntimeException ignored) {
            partial = true;
        }
    }

    private static int index(JSONObject object, String key, int fallback) {
        return object.get(key) instanceof Number number ? number.intValue() : fallback;
    }

    private void add(String type, int output, int part, Object fragment) {
        if (!(fragment instanceof String value) || value.isEmpty()) return;
        if (length == LIMIT || type.length() > 96) { partial = true; return; }
        var key = new Field(type, output, part);
        if (fields.size() == MAX_FIELDS && !fields.containsKey(key)) { partial = true; return; }
        int count = Math.min(LIMIT - length, value.length());
        fields.computeIfAbsent(key, k -> new StringBuilder()).append(value, 0, count);
        length += count;
        if (count < value.length()) partial = true;
    }

    /** 同一次 JSON 扫描共用发现数量上限，各字符串独立匹配。 */
    String scanBody() {
        return JSON.toJSONString(fields.values().stream().map(StringBuilder::toString).toList());
    }

    boolean partial() { return partial; }
}
