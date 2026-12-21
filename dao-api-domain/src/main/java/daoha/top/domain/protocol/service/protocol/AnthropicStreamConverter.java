package daoha.top.domain.protocol.service.protocol;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import daoha.top.domain.gateway.service.billing.TokenUsage;

import java.util.HashSet;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;

/** 每个上游尝试独享。输入为 Chat 的 data JSON，输出为 Messages 的具名事件 JSON。 */
public final class AnthropicStreamConverter {
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();
    // 工具参数需要在关闭块之前校验，不能让不受信任的上游无限累积状态。
    private static final int MAX_BUFFERED_CHARS = 8 * 1024 * 1024;
    private static final int MAX_CALLS = 1024;

    private final String model;
    private final Consumer<String> emit;
    private final TokenUsage usage = new TokenUsage();
    private final Map<Integer, Tool> calls = new TreeMap<>();
    private final StringBuilder trailingText = new StringBuilder();
    private int buffered;
    private int blockIndex;
    private boolean started;
    private boolean textOpen;
    private boolean hasContent;
    private boolean refused;
    private boolean terminal;
    private String finishReason;

    public AnthropicStreamConverter(String clientModel, Consumer<String> emit) {
        this.model = clientModel;
        this.emit = emit;
    }

    public void accept(String data) {
        if (terminal) throw invalid();
        try {
            JsonNode chunk = JSON.readTree(data);
            JsonNode choices = chunk.path("choices");
            if (chunk.hasNonNull("error") || !choices.isArray() || choices.size() > 1) throw invalid();
            // include_usage 会在 finish_reason 后另发 choices=[]，必须等到真正结束再发 message_delta。
            if (chunk.hasNonNull("usage")) usage.observe(data);
            if (choices.isEmpty()) return;
            JsonNode choice = choices.get(0);
            if (finishReason != null || index(choice) != 0) throw invalid();
            JsonNode delta = choice.path("delta");
            String reason = string(choice, "finish_reason");
            if (!delta.isObject() && reason.isEmpty()) throw invalid();
            if (!started) startMessage(string(chunk, "id"));
            hasContent |= delta.hasNonNull("content");
            text(string(delta, "content"));
            String refusal = string(delta, "refusal");
            if (!refusal.isEmpty()) {
                refused = true;
                text(refusal);
            }
            // Chat reasoning_content 不具备 Anthropic 的签名语义，不作为外显文本发送。
            if (delta.hasNonNull("tool_calls")) {
                JsonNode tools = delta.get("tool_calls");
                if (!tools.isArray()) throw invalid();
                for (JsonNode tool : tools) {
                    if (!tool.hasNonNull("index") && (tools.size() > 1 || calls.size() > 1)) throw invalid();
                    String type = string(tool, "type");
                    if (!type.isEmpty() && !"function".equals(type)) throw invalid();
                    tool(index(tool), string(tool, "id"), tool.path("function"), false);
                }
            }
            if (delta.hasNonNull("function_call")) tool(0, "", delta.get("function_call"), true);
            if (!reason.isEmpty()) finishReason = reason;
        } catch (JsonProcessingException | IllegalArgumentException e) {
            terminal = true;
            throw invalid();
        } catch (RuntimeException e) {
            terminal = true;
            throw e;
        }
    }

    /** 只在上游成功结束后调用。出错时由网关写入 error 事件，绝不补发成功终止帧。 */
    public void finish() {
        if (terminal) throw invalid();
        terminal = true;
        if (!started || finishReason == null) throw invalid();
        String stop;
        try {
            stop = AnthropicConverter.stopReason(finishReason, !calls.isEmpty(), refused);
            // 客户端可能在 content_block_stop 就执行工具。截断和拒绝必须在此之前终止。
            if (!calls.isEmpty() && !"tool_use".equals(stop)) throw invalid();
            if ("end_turn".equals(stop) && !hasContent) throw invalid();
            int expected = 0;
            var ids = new HashSet<String>();
            for (var entry : calls.entrySet()) {
                Tool tool = entry.getValue();
                if (entry.getKey() != expected++ || tool.id.isBlank() || tool.name.toString().isBlank() || !ids.add(tool.id)) {
                    throw invalid();
                }
                AnthropicConverter.toolInput(tool.arguments.toString());
            }
        } catch (IllegalArgumentException e) {
            throw invalid();
        }
        if (calls.isEmpty() && !textOpen) writeText("");
        if (textOpen) stopBlock();
        for (Tool tool : calls.values()) {
            if (!tool.opened) openTool(tool);
            stopBlock();
        }
        if (!trailingText.isEmpty()) {
            writeText(trailingText.toString());
            stopBlock();
        }
        ObjectNode event = event("message_delta");
        event.putObject("delta").put("stop_reason", stop).putNull("stop_sequence");
        event.putObject("usage").put("input_tokens", usage.input()).put("output_tokens", usage.output());
        emit.accept(event.toString());
        emit.accept(event("message_stop").toString());
    }

    private void startMessage(String upstreamId) {
        started = true;
        ObjectNode event = event("message_start");
        ObjectNode message = event.putObject("message");
        message.put("id", upstreamId.isBlank() ? "msg_" + UUID.randomUUID() : upstreamId)
                .put("type", "message").put("role", "assistant").put("model", model)
                .putNull("stop_reason").putNull("stop_sequence").putArray("content");
        message.putObject("usage").put("input_tokens", usage.input()).put("output_tokens", 0);
        emit.accept(event.toString());
    }

    private void text(String part) {
        if (part.isEmpty()) return;
        if (calls.isEmpty()) {
            writeText(part);
        } else {
            buffer(part);
            trailingText.append(part);
        }
    }

    private void writeText(String part) {
        if (!textOpen) {
            ObjectNode start = block("content_block_start");
            start.putObject("content_block").put("type", "text").put("text", "");
            emit.accept(start.toString());
            textOpen = true;
        }
        ObjectNode event = block("content_block_delta");
        event.putObject("delta").put("type", "text_delta").put("text", part);
        emit.accept(event.toString());
    }

    private void stopBlock() {
        emit.accept(block("content_block_stop").toString());
        blockIndex++;
        textOpen = false;
    }

    private static final class Tool {
        String id = "";
        final StringBuilder name = new StringBuilder();
        final StringBuilder arguments = new StringBuilder();
        boolean opened;
        final boolean legacy;

        Tool(boolean legacy) {
            this.legacy = legacy;
            if (legacy) id = "call_" + UUID.randomUUID();
        }
    }

    /** Chat 允许工具增量交错。Messages 同时只能打开一个块，后续工具按上游 index 排队。 */
    private void tool(int index, String id, JsonNode function, boolean legacy) {
        if (index < 0 || index >= MAX_CALLS) throw invalid();
        // 元数据和 function 可在不同分片中出现。
        if (!function.isObject() && id.isEmpty()) throw invalid();
        Tool tool = calls.computeIfAbsent(index, ignored -> new Tool(legacy));
        if (tool.legacy != legacy) throw invalid();
        String name = string(function, "name");
        String args = string(function, "arguments");
        buffer(id);
        buffer(name);
        buffer(args);
        if (!id.isEmpty()) {
            if (!tool.id.isEmpty() && !tool.id.equals(id)) throw invalid();
            tool.id = id;
        }
        if (!name.isEmpty() && !name.contentEquals(tool.name)) {
            if (tool.opened) throw invalid();
            tool.name.append(name);
        }
        tool.arguments.append(args);
        if (tool.opened) {
            if (!args.isEmpty()) writeArguments(args);
        } else if (index == 0 && !tool.id.isBlank() && !tool.name.isEmpty() && !tool.arguments.isEmpty()) {
            if (tool.name.toString().isBlank()) throw invalid();
            if (textOpen) stopBlock();
            openTool(tool);
        }
    }

    private void openTool(Tool tool) {
        tool.opened = true;
        ObjectNode start = block("content_block_start");
        start.putObject("content_block").put("type", "tool_use").put("id", tool.id)
                .put("name", tool.name.toString()).putObject("input");
        emit.accept(start.toString());
        writeArguments(tool.arguments.toString());
    }

    private void writeArguments(String part) {
        ObjectNode event = block("content_block_delta");
        event.putObject("delta").put("type", "input_json_delta").put("partial_json", part);
        emit.accept(event.toString());
    }

    private void buffer(String part) {
        if (part.length() > MAX_BUFFERED_CHARS - buffered) throw invalid();
        buffered += part.length();
    }

    private ObjectNode block(String type) {
        return event(type).put("index", blockIndex);
    }

    private static ObjectNode event(String type) {
        return JSON.createObjectNode().put("type", type);
    }

    private static int index(JsonNode item) {
        if (!item.hasNonNull("index")) return 0;
        JsonNode value = item.get("index");
        if (!value.isIntegralNumber() || !value.canConvertToInt()) throw invalid();
        return value.intValue();
    }

    private static String string(JsonNode object, String field) {
        JsonNode value = object.get(field);
        if (value == null || value.isNull()) return "";
        if (!value.isTextual()) throw invalid();
        return value.textValue();
    }

    private static IllegalStateException invalid() {
        return new IllegalStateException("Invalid Chat Completions stream");
    }
}
