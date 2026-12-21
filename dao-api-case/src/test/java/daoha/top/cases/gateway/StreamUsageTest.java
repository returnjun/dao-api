package daoha.top.cases.gateway;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StreamUsageTest {
    @Test
    void readsChatUsageWithoutAddingResponsesEventHeaders() {
        var stream = new ProxyServiceCase.StreamUsage();
        assertEquals("", stream.accept("""
                {"choices":[],"usage":{"prompt_tokens":13,"completion_tokens":4,"total_tokens":17}}
                """, false));
        assertEquals(17, stream.usage.total());
        assertTrue(stream.usage.complete(false));
    }

    @Test
    void preservesResponsesTerminalEventsAndComputesMissingTotal() {
        var stream = new ProxyServiceCase.StreamUsage();
        assertEquals("event: response.completed\n", stream.accept("""
                {"type":"response.completed","response":{"usage":{"input_tokens":7,"output_tokens":9}}}
                """, true));
        assertTrue(stream.finished);
        assertEquals(16, stream.usage.total());
    }

    @Test
    void messageUsageCanSpanFramesAndRequiresCompleteCountsToSettle() {
        var stream = new ProxyServiceCase.StreamUsage();
        stream.accept("""
                {"type":"message_start","message":{"usage":{"input_tokens":21,"output_tokens":0}}}
                """, false);
        assertFalse(stream.usage.complete(false));
        stream.accept("""
                {"type":"message_delta","usage":{"output_tokens":7}}
                """, false);
        assertTrue(stream.usage.complete(false));
        assertEquals(28, stream.usage.total());
    }
}
