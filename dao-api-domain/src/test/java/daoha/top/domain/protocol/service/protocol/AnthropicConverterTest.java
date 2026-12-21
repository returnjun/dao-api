package daoha.top.domain.protocol.service.protocol;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static daoha.top.domain.protocol.service.protocol.AnthropicConverter.*;
import static org.junit.jupiter.api.Assertions.*;

class AnthropicConverterTest {
    private static JSONObject request() {
        return JSON.parseObject("""
                {"model":"alias","max_tokens":80,"stream":true,"system":[
                   {"type":"text","text":"system","cache_control":{"type":"ephemeral"}},
                   {"type":"text","text":" instruction"}],
                 "metadata":{"user_id":"private-id"},"temperature":0,"stop_sequences":["END"],
                 "messages":[{"role":"user","content":"Run"}],
                 "tools":[{"name":"sum","strict":true,"description":"sum numbers",
                    "input_schema":{"type":"object","properties":{"n":{"type":"integer"}},
                    "required":["n"],"additionalProperties":false}}],
                 "tool_choice":{"type":"tool","name":"sum","disable_parallel_tool_use":true}}
                """);
    }

    @Test
    void keepsSchemaSystemLimitsAndNamedToolWithoutForwardingMetadata() {
        var original = request();
        String before = original.toJSONString();
        JSONObject wire = toChat(original);
        assertEquals(before, original.toJSONString());
        assertFalse(wire.toJSONString().contains("private-id"));
        assertFalse(wire.toJSONString().contains("cache_control"));
        assertEquals("system instruction", wire.getJSONArray("messages").getJSONObject(0).getString("content"));
        assertEquals("Run", wire.getJSONArray("messages").getJSONObject(1).getString("content"));
        assertEquals(80, wire.getIntValue("max_tokens"));
        assertEquals(0, wire.getIntValue("temperature"));
        assertEquals(List.of("END"), wire.get("stop"));
        assertTrue(wire.getJSONObject("stream_options").getBooleanValue("include_usage"));
        JSONObject fn = wire.getJSONArray("tools").getJSONObject(0).getJSONObject("function");
        assertEquals(original.getJSONArray("tools").getJSONObject(0).get("input_schema"), fn.get("parameters"));
        assertTrue(fn.getBooleanValue("strict"));
        assertEquals("function", wire.getJSONObject("tool_choice").getString("type"));
        assertEquals("sum", wire.getJSONObject("tool_choice").getJSONObject("function").getString("name"));
        assertEquals(false, wire.get("parallel_tool_calls"));
    }

    @Test
    void convertsChoiceModesAndRejectsUnregisteredTool() {
        var input = request();
        for (String type : List.of("any", "auto", "none")) {
            input.put("tool_choice", Map.of("type", type));
            assertEquals(type.equals("any") ? "required" : type, toChat(input).get("tool_choice"));
        }
        input.put("tool_choice", Map.of("type", "tool", "name", "unknown"));
        assertThrows(IllegalArgumentException.class, () -> toChat(input));
    }

    @Test
    void transfersToolResultsBeforeFollowupAndKeepsParallelCallIdsAndNullArguments() {
        var input = request();
        input.put("messages", JSON.parseArray("""
                [{"role":"user","content":"calculate"},
                 {"role":"assistant","content":[
                   {"type":"text","text":"Checking."},
                   {"type":"tool_use","id":"a","name":"sum","input":{"n":null}},
                   {"type":"tool_use","id":"b","name":"sum","input":{"n":42}}]},
                 {"role":"user","content":[
                   {"type":"tool_result","tool_use_id":"b","content":[{"type":"text","text":"42"}]},
                   {"type":"tool_result","tool_use_id":"a","content":"missing","is_error":true},
                   {"type":"text","text":"Continue."}]}]
                """));
        JSONArray messages = toChat(input).getJSONArray("messages");
        assertEquals(6, messages.size());
        var assistant = messages.getJSONObject(2);
        assertEquals("Checking.", assistant.get("content"));
        JSONArray calls = assistant.getJSONArray("tool_calls");
        assertEquals(2, calls.size());
        assertEquals("{\"n\":null}", calls.getJSONObject(0).getJSONObject("function").getString("arguments"));
        assertEquals("tool", messages.getJSONObject(3).getString("role"));
        assertEquals("b", messages.getJSONObject(3).getString("tool_call_id"));
        assertEquals("42", messages.getJSONObject(3).getString("content"));
        assertEquals("a", messages.getJSONObject(4).getString("tool_call_id"));
        assertTrue(JSON.parseObject(messages.getJSONObject(4).getString("content")).getBooleanValue("is_error"));
        assertEquals("Continue.", messages.getJSONObject(5).getString("content"));
    }

    @Test
    void preservesMixedTextAndImageOrder() {
        var source = request();
        source.getJSONArray("messages").getJSONObject(0).put("content", JSON.parseArray("""
                [{"type":"image","source":{"type":"url","url":"https://example.com/x.jpg"}},
                 {"type":"text","text":"compare"},
                 {"type":"image","source":{"type":"base64","media_type":"image/png","data":"iVBORw=="}}]
                """));
        var parts = toChat(source).getJSONArray("messages").getJSONObject(1).getJSONArray("content");
        assertEquals("https://example.com/x.jpg", parts.getJSONObject(0).getJSONObject("image_url").getString("url"));
        assertEquals("compare", parts.getJSONObject(1).getString("text"));
        assertEquals("data:image/png;base64,iVBORw==", parts.getJSONObject(2).getJSONObject("image_url").getString("url"));
    }

    @Test
    void rejectsUnsupportedFeaturesAndUnmatchedResultsWithoutEchoingSensitiveFields() {
        for (var override : List.of(
                Map.of("tools", List.of(Map.of("type", "web_search_20250305"))),
                Map.of("messages", List.of(Map.of("role", "user", "content", List.of(
                        Map.of("type", "tool_result", "tool_use_id", "private-value"))))),
                Map.of("messages", List.of(Map.of("role", "assistant", "content", List.of(
                        Map.of("type", "thinking", "thinking", "private-value"))))),
                Map.of("thinking", Map.of("type", "enabled")),
                Map.of("private-value", "unexpected"),
                Map.of("max_tokens", 1.25))) {
            var source = request();
            source.putAll(override);
            var e = assertThrows(IllegalArgumentException.class, () -> toChat(source));
            assertFalse(e.getMessage().contains("private-value"));
            assertNull(e.getCause());
        }
    }

    @Test
    void convertsNonStreamingToolsAndUsageWithClientModelAndNullFields() {
        String encoded = openaiToAnthropic("""
                {"id":"chatcmpl-1","model":"internal-name",
                 "choices":[{"finish_reason":"tool_calls","message":{"role":"assistant","content":"Check",
                 "tool_calls":[{"id":"c","type":"function","function":{"name":"sum",
                 "arguments":"{\\"n\\":42,\\"extra\\":null}"}}]}}],
                 "usage":{"prompt_tokens":50,"completion_tokens":11,"total_tokens":61}}
                """, "alias");
        assertFalse(encoded.contains("internal-name"));
        assertTrue(encoded.contains("\"stop_sequence\":null"));
        assertTrue(encoded.contains("\"extra\":null"));
        JSONObject result = JSON.parseObject(encoded);
        assertEquals("message", result.get("type"));
        assertEquals("alias", result.get("model"));
        assertEquals("tool_use", result.get("stop_reason"));
        assertEquals(50, result.getJSONObject("usage").getIntValue("input_tokens"));
        assertEquals(11, result.getJSONObject("usage").getIntValue("output_tokens"));
        var blocks = result.getJSONArray("content");
        assertEquals("Check", blocks.getJSONObject(0).getString("text"));
        assertEquals("c", blocks.getJSONObject(1).getString("id"));
        assertEquals(42, blocks.getJSONObject(1).getJSONObject("input").getIntValue("n"));
    }

    @Test
    void rejectsIncompleteTruncatedAmbiguousOrNonObjectToolInput() {
        assertTrue(toolInput("{}").isEmpty());
        for (String bad : List.of("", "null", "[]", "{\"a\":1,\"a\":2}", "{\"a\":1}{}", "{\"a\":1")) {
            var e = assertThrows(IllegalArgumentException.class, () -> toolInput(bad));
            assertEquals("arguments", e.getMessage());
            assertNull(e.getCause());
        }
        assertThrows(IllegalArgumentException.class, () -> stopReason("tool_calls", false, false));
        assertThrows(IllegalArgumentException.class, () -> stopReason("unknown", false, false));
        assertThrows(IllegalArgumentException.class, () -> fromChat(new JSONObject(), "alias"));
    }

    @Test
    void neverExecutesCallsWhenOutputWasTruncatedOrRefused() {
        JSONObject source = JSON.parseObject("""
                {"choices":[{"message":{"tool_calls":[{"id":"a","function":{"name":"calc","arguments":"{"}}]},
                             "finish_reason":"length"}]}
                """);
        var reply = fromChat(source, "alias");
        assertEquals("max_tokens", reply.get("stop_reason"));
        assertFalse(reply.toJSONString().contains("tool_use"));
        assertEquals("refusal", stopReason("content_filter", true, false));
        assertEquals("refusal", stopReason("stop", true, true));
        assertEquals("tool_use", stopReason("stop", true, false));
        assertEquals("end_turn", stopReason("stop", false, false));
    }
}
