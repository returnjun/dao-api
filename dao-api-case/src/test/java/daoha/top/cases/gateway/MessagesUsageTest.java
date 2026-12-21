package daoha.top.cases.gateway;

import com.alibaba.fastjson.JSON;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MessagesUsageTest {
    @Test
    void usageIncludesSeparateCacheCountersWithoutDoubleCountingChat() {
        var usage = new ProxyServiceCase.StreamUsage();
        assertEquals("event: message_start\n", usage.accept("""
                {"type":"message_start","message":{"usage":{"input_tokens":7,"cache_read_input_tokens":128,
                "cache_creation_input_tokens":4,"output_tokens":0}}}
                """, true));
        assertFalse(usage.usage.complete(false));
        usage.accept("""
                {"type":"message_delta","usage":{"output_tokens":11}}
                """, true);
        assertEquals("event: message_stop\n", usage.accept("{\"type\":\"message_stop\"}", true));
        assertTrue(usage.finished);
        assertEquals(150, usage.usage.total());

        var chat = new ProxyServiceCase.StreamUsage();
        chat.accept("""
                {"usage":{"prompt_tokens":32,"prompt_tokens_details":{"cached_tokens":16},"completion_tokens":3}}
                """, false);
        assertEquals(35, chat.usage.total());
    }

    @Test
    void excludesAgentInvocationsAndHistoryFromTheTextCache() {
        assertTrue(ProxyServiceCase.safeToCache(JSON.parseObject("""
                {"messages":[{"role":"user","content":"hello"}]}
                """)));
        assertFalse(ProxyServiceCase.safeToCache(JSON.parseObject("""
                {"messages":[],"tools":[{"type":"function"}]}
                """)));
        assertFalse(ProxyServiceCase.safeToCache(JSON.parseObject("""
                {"messages":[{"role":"assistant","tool_calls":[]},{"role":"tool","content":"done"}]}
                """)));
    }
}
