package daoha.top.domain.protocol.service.protocol;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 直接验证输入 JSON 与输出事件序列，无网络或渠道替身。 */
class AnthropicStreamConverterTest {
    private final List<JSONObject> events = new ArrayList<>();
    private final AnthropicStreamConverter stream = new AnthropicStreamConverter("client-model", json -> {
        assertFalse(json.contains("\n"));
        assertFalse(json.contains("\r"));
        events.add(JSON.parseObject(json));
    });

    private List<String> types() {
        return events.stream().map(e -> e.getString("type")).toList();
    }

    @Test
    void streamsTextBeforeCompletionAndWaitsForUsageTail() {
        stream.accept("""
                {"id":"chatcmpl_123","model":"upstream-alias","choices":[{"index":0,"delta":{"role":"assistant","content":""}}]}
                """);
        stream.accept("""
                {"choices":[{"delta":{"reasoning_content":"private"}}]}
                """);
        assertEquals(List.of("message_start"), types());
        JSONObject message = events.get(0).getJSONObject("message");
        assertEquals("assistant", message.getString("role"));
        assertEquals("client-model", message.getString("model"));
        assertTrue(message.containsKey("stop_reason"));
        assertNull(message.get("stop_reason"));
        assertTrue(message.containsKey("stop_sequence"));
        assertNull(message.get("stop_sequence"));
        assertTrue(message.getJSONArray("content").isEmpty());

        stream.accept("""
                {"choices":[{"index":0,"delta":{"content":"你好\\n"}}]}
                """);
        assertEquals("你好\n", events.get(2).getJSONObject("delta").getString("text"));
        stream.accept("""
                {"choices":[{"delta":{"content":"🌍"},"finish_reason":"stop"}]}
                """);
        stream.accept("""
                {"choices":[],"usage":{"prompt_tokens":41,"completion_tokens":3,"total_tokens":44}}
                """);
        assertFalse(types().contains("message_stop"));
        stream.finish();

        assertEquals(List.of("message_start", "content_block_start", "content_block_delta", "content_block_delta",
                "content_block_stop", "message_delta", "message_stop"), types());
        assertFalse(events.toString().contains("private"));
        assertEquals("🌍", events.get(3).getJSONObject("delta").getString("text"));
        assertEquals("end_turn", events.get(5).getJSONObject("delta").getString("stop_reason"));
        assertEquals(41, events.get(5).getJSONObject("usage").getIntValue("input_tokens"));
        assertEquals(3, events.get(5).getJSONObject("usage").getIntValue("output_tokens"));
        assertThrows(IllegalStateException.class, stream::finish);
        assertEquals(7, events.size());
    }

    @Test
    void parallelToolsKeepOriginalIdsAndArgumentsInSequentialBlocks() {
        stream.accept("""
                {"choices":[{"delta":{"content":"查一下"}}]}
                """);
        stream.accept("""
                {"choices":[{"delta":{"tool_calls":[
                  {"index":0,"id":"call_a","type":"function","function":{"name":"look_","arguments":""}},
                  {"index":1,"id":"call_b","type":"function","function":{"name":"compare","arguments":"{\\"n\\":"}}
                ]}}]}
                """);
        stream.accept("""
                {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"name":"up","arguments":"{\\"city\\":"}}]}}]}
                """);
        assertEquals("content_block_delta", events.get(5).getString("type"));
        assertEquals("input_json_delta", events.get(5).getJSONObject("delta").getString("type"));
        assertEquals("{\"city\":", events.get(5).getJSONObject("delta").getString("partial_json"));
        stream.accept("""
                {"choices":[{"delta":{"tool_calls":[
                  {"index":1,"function":{"arguments":"2}"}},
                  {"index":0,"function":{"arguments":"\\"北京\\"}"}}
                ]},"finish_reason":"tool_calls"}]}
                """);
        stream.finish();

        assertEquals(List.of("message_start", "content_block_start", "content_block_delta", "content_block_stop",
                "content_block_start", "content_block_delta", "content_block_delta", "content_block_stop",
                "content_block_start", "content_block_delta", "content_block_stop", "message_delta", "message_stop"), types());
        assertEquals(List.of(0, 0, 0, 1, 1, 1, 1, 2, 2, 2),
                events.subList(1, 11).stream().map(e -> e.getInteger("index")).toList());
        JSONObject first = events.get(4).getJSONObject("content_block");
        assertEquals("tool_use", first.getString("type"));
        assertEquals("call_a", first.getString("id"));
        assertEquals("look_up", first.getString("name"));
        assertTrue(first.getJSONObject("input").isEmpty());
        assertEquals("\"北京\"}", events.get(6).getJSONObject("delta").getString("partial_json"));
        assertEquals("call_b", events.get(8).getJSONObject("content_block").getString("id"));
        assertEquals("{\"n\":2}", events.get(9).getJSONObject("delta").getString("partial_json"));
        assertEquals("tool_use", events.get(11).getJSONObject("delta").getString("stop_reason"));
    }

    @Test
    void rejectsTruncationBeforeFinishReasonEvenWhenThereWasText() {
        stream.accept("""
                {"choices":[{"delta":{"content":"partial"}}]}
                """);
        assertThrows(IllegalStateException.class, stream::finish);
        assertFalse(types().contains("message_stop"));
    }

    @Test
    void refusesToCloseMalformedToolInputOrReportSuccessfulStop() {
        stream.accept("""
                {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_a","function":{"name":"f","arguments":"{\\"key\\":"}}]},"finish_reason":"tool_calls"}]}
                """);
        assertThrows(IllegalStateException.class, stream::finish);
        assertFalse(types().contains("content_block_stop"));
        assertFalse(types().contains("message_stop"));
    }

    @Test
    void rejectsAmbiguousChoiceOrErrorAndKeepsDiagnosticsPrivate() {
        for (String bad : List.of(
                "{\"error\":{\"message\":\"private\"}}",
                "{\"choices\":[{\"index\":0},{\"index\":1}]}",
                "{\"choices\":[{\"index\":1,\"delta\":{\"content\":\"private\"}}]}",
                "{\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":-1}]}}]}",
                "{\"choices\":[],\"choices\":[]}",
                "{\"choices\":[]} \"private\"",
                "private")) {
            var converter = new AnthropicStreamConverter("model", ignored -> {});
            var ex = assertThrows(IllegalStateException.class, () -> converter.accept(bad));
            assertFalse(ex.getMessage().contains("private"));
            assertNull(ex.getCause());
            assertThrows(IllegalStateException.class, converter::finish);
        }
    }

    @Test
    void mapsLengthCorrectlyAndRejectsNewDataAfterStop() {
        stream.accept("""
                {"choices":[{"delta":{"content":"limited"},"finish_reason":"length"}]}
                """);
        stream.finish();
        assertEquals("max_tokens", events.get(4).getJSONObject("delta").getString("stop_reason"));
        assertThrows(IllegalStateException.class, () -> stream.accept("{}"));
    }

    @Test
    void rejectsDuplicateToolIdsBeforeClosingAnyToolBlock() {
        stream.accept("""
                {"choices":[{"delta":{"tool_calls":[
                  {"index":0,"id":"call_same","function":{"name":"f","arguments":"{}"}},
                  {"index":1,"id":"call_same","function":{"name":"g","arguments":"{}"}}
                ]},"finish_reason":"tool_calls"}]}
                """);
        assertThrows(IllegalStateException.class, stream::finish);
        assertFalse(types().contains("content_block_stop"));
        assertFalse(types().contains("message_stop"));
    }

    @Test
    void truncatedToolCannotBeExecutedEvenWhenItsArgumentsAreComplete() {
        stream.accept("""
                {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_a","function":{"name":"f","arguments":"{}"}}]},"finish_reason":"length"}]}
                """);
        assertThrows(IllegalStateException.class, stream::finish);
        assertFalse(types().contains("content_block_stop"));
        assertFalse(types().contains("message_stop"));
    }
}
