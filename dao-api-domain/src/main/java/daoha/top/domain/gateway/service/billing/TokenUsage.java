package daoha.top.domain.gateway.service.billing;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;

import java.math.BigDecimal;

/** 单次上游调用的累计用量。普通响应与 SSE 共享解析规则，缺字段不视为已报告 0。 */
public final class TokenUsage {
    private Long input;
    private Long output;
    private Long total;

    public void observe(String body) {
        if (body == null || !body.contains("\"usage\"")) return;
        try {
            observe(JSON.parseObject(body));
        } catch (RuntimeException ignored) {
            // 解析失败时不写日志原文，缺少完整用量时计费保留预扣。
        }
    }

    public void observe(JSONObject frame) {
        if (frame == null) return;
        String type = frame.getString("type");
        boolean start = "message_start".equals(type);
        if (start) frame = frame.getJSONObject("message");
        else if ("response.completed".equals(type) || "response.incomplete".equals(type)) {
            frame = frame.getJSONObject("response");
        }
        if (frame == null || !(frame.get("usage") instanceof JSONObject usage)) return;
        Long nextInput = tokens(usage, "prompt_tokens", "input_tokens");
        if (nextInput != null) {
            // Anthropic reports uncached input separately. OpenAI cached_tokens is a subset of prompt_tokens.
            if (!usage.containsKey("prompt_tokens")) {
                Long read = tokens(usage, "cache_read_input_tokens", null);
                Long created = tokens(usage, "cache_creation_input_tokens", null);
                if (read != null) nextInput = add(nextInput, read);
                if (created != null) nextInput = add(nextInput, created);
            }
            input = nextInput;
        }
        if (start) return; // message_start 的输出数量尚未结算。
        Long nextOutput = tokens(usage, "completion_tokens", "output_tokens");
        Long nextTotal = tokens(usage, "total_tokens", null);
        if (nextOutput != null) output = nextOutput;
        if (nextTotal != null) total = nextTotal;
    }

    private static Long tokens(JSONObject usage, String field, String alternate) {
        Object value = usage.get(field);
        if (value == null && alternate != null) value = usage.get(alternate);
        if (!(value instanceof Number number)) return null;
        try {
            long count = new BigDecimal(number.toString()).longValueExact();
            return count >= 0 ? count : null;
        } catch (ArithmeticException | NumberFormatException invalid) {
            return null;
        }
    }

    public boolean complete(boolean inputOnly) { return input != null && (inputOnly || output != null); }
    public long input() { return input == null ? 0L : input; }
    public long output() { return output == null ? 0L : output; }

    private static long add(long a, long b) {
        return Long.MAX_VALUE - a < b ? Long.MAX_VALUE : a + b;
    }

    public long total() {
        return Math.max(add(input(), output()), total == null ? 0L : total);
    }
}
