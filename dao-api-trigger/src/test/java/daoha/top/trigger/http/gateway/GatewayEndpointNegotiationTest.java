package daoha.top.trigger.http.gateway;

import org.junit.jupiter.api.Test;

import static daoha.top.trigger.http.gateway.GatewayController.requestsStream;
import static org.junit.jupiter.api.Assertions.*;

class GatewayEndpointNegotiationTest {
    @Test
    void explicitTopLevelFlagTakesPrecedence() {
        assertTrue(requestsStream("{\"stream\":true}", "application/json"));
        assertFalse(requestsStream("{\"stream\":false}", "text/event-stream"));
        assertFalse(requestsStream("{\"tools\":[{\"input_schema\":{\"stream\":true}}]}", "*/*"));
    }

    @Test
    void requiresAnExplicitAcceptableEventStreamWhenFlagIsAbsent() {
        assertTrue(requestsStream("{}", "application/json, TEXT/EVENT-STREAM;q=0.8"));
        assertFalse(requestsStream("{}", "application/json, text/event-stream;q=0"));
        assertFalse(requestsStream("{}", "text/event-stream-extra"));
        assertFalse(requestsStream("{}", "text/*"));
    }

    @Test
    void malformedRequestsRemainOnTheUncommittedJsonPath() {
        assertFalse(requestsStream(null, "text/event-stream"));
        assertFalse(requestsStream("{", "text/event-stream"));
        assertFalse(requestsStream("{\"stream\":\"true\"}", "text/event-stream"));
    }
}
