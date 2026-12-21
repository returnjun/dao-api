package daoha.top.infrastructure.adapter.port;

import daoha.top.domain.gateway.model.valobj.UpstreamHttpException;
import daoha.top.infrastructure.adapter.port.BaseHttpAdaptor.StreamFormat;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class UpstreamProblemTest {
    private static final String REQUEST_ID = "req_1234567890abcdef";

    @Test
    void extractsOnlyKnownErrorCodeAndParameterAndPreservesHttpStatus() {
        String json = """
                {"error":{"message":"sensitive request","code":"unsupported_parameter",
                          "type":"invalid_request_error","param":"max_tokens"}}
                """;
        var problem = UpstreamProblem.http(400, json);
        assertEquals(new UpstreamProblem(400, "unsupported_parameter", "max_tokens"), problem);
        var failure = problem.exception(REQUEST_ID);
        assertEquals(400, failure.status());
        assertEquals(REQUEST_ID, failure.requestId());
        assertEquals("max_tokens", failure.parameter());
        assertEquals("unsupported_parameter", failure.errorCode());
        assertFalse(failure.getMessage().contains("sensitive"));
        assertFalse(new UpstreamHttpException(422, json).getMessage().contains("sensitive"));
        assertEquals(422, UpstreamProblem.http(422, json).status());
    }

    @Test
    void identifiesSchemaErrorsWithoutRetainingSchemaContent() {
        assertEquals(new UpstreamProblem(400, "invalid_json_schema", "response_format"), UpstreamProblem.http(400,
                """
                {"error":{"type":"invalid_request_error","code":"invalid_json_schema","param":"response_format",
                          "message":"Private schema data"}}
                """));
        assertEquals(new UpstreamProblem(400, "invalid_function_parameters", "tools[1].function.parameters"),
                UpstreamProblem.embedded("error", """
                {"code":"invalid_function_parameters","param":"tools[1].function.parameters"}
                """));
        assertNull(UpstreamProblem.http(400,
                "{\"error\":{\"param\":\"response_format.json_schema.schema.properties.private\"}}").parameter());
    }

    @Test
    void dropsUnknownFieldsOversizeBodiesAndAmbiguousJson() {
        var generic = new UpstreamProblem(429, "upstream_http_error", null);
        assertEquals(generic, UpstreamProblem.http(429, null));
        assertEquals(generic, UpstreamProblem.http(429, "<html>access denied</html>"));
        assertEquals(generic, UpstreamProblem.http(429,
                "{\"error\":{\"code\":\"weekly_quota_exceeded\",\"code\":\"duplicate\"}}"));
        assertEquals(generic, UpstreamProblem.http(429,
                "{\"error\":{\"code\":\"weekly_quota_exceeded\",\"message\":\"" + "a".repeat(32768) + "\"}}"));
        assertEquals(generic, UpstreamProblem.http(429,
                "{\"error\":{\"param\":\"tools[0].function.private\",\"type\":\"user_value\",\"code\":\"sk-confidential\"}}"));
    }

    @Test
    void distinguishesBillingErrorsFromThrottlingAndValidatesRequestId() {
        for (String code : List.of("insufficient_quota", "weekly_quota_exceeded", "rate_limit_exceeded",
                "credit_balance_exhausted", "organization_spend_limit_exceeded", "project_spend_limit_exceeded")) {
            var result = UpstreamProblem.http(429, "{\"error\":{\"code\":\"" + code + "\"}}");
            assertEquals(code, result.errorCode());
        }
        assertEquals(REQUEST_ID, UpstreamProblem.requestId(REQUEST_ID, null));
        assertNull(UpstreamProblem.requestId(REQUEST_ID, "1234567890abcdef"));
        assertNull(UpstreamProblem.requestId("req_" + "a".repeat(80), null));
        assertNull(UpstreamProblem.requestId("req_sk-confidential", null));
        assertNull(UpstreamProblem.requestId("req_12345678\nx-header", null));
        assertNull(UpstreamProblem.requestId("Bearer secret", null));
    }

    @Test
    void recognizesErrorEventsInBothOpenAiProtocols() {
        assertEquals(new UpstreamProblem(400, "unsupported_value", "temperature"), UpstreamProblem.embedded(null,
                "{\"type\":\"error\",\"code\":\"unsupported_value\",\"param\":\"temperature\"}"));
        assertEquals(new UpstreamProblem(429, "rate_limit_exceeded", null), UpstreamProblem.embedded(null,
                "{\"type\":\"response.failed\",\"response\":{\"error\":{\"code\":\"rate_limit_exceeded\"}}}"));
        assertEquals(new UpstreamProblem(403, "permission_error", null), UpstreamProblem.embedded("error",
                "{\"type\":\"error\",\"error\":{\"type\":\"permission_error\"}}"));
        assertEquals(new UpstreamProblem(400, "invalid_request_error", "messages[0].tool_calls[1].function.arguments"),
                UpstreamProblem.embedded(null, """
                {"error":{"type":"invalid_request_error","param":"messages[0].tool_calls[1].function.arguments"}}
                """));
        assertEquals(502, UpstreamProblem.embedded("error", "upstream notes").status());
        assertNull(UpstreamProblem.embedded(null, "{\"error\":null,\"status\":\"completed\"}"));
        assertNull(UpstreamProblem.embedded(null, "{\"choices\":[{\"delta\":{\"content\":\"error\"}}]}"));
    }

    @Test
    void neverForwardsFailuresAsToolOutput() {
        var chunks = new ArrayList<String>();
        String wire = "event: error\n" + "data: {\"code\":\"invalid_request_error\",\"message\":\"private\"}\n\n";
        var failed = assertThrows(UpstreamHttpException.class,
                () -> BaseHttpAdaptor.readStream(new BufferedReader(new StringReader(wire)), REQUEST_ID, StreamFormat.CHAT, chunks::add));
        assertEquals(REQUEST_ID, failed.requestId());
        assertEquals(400, failed.status());
        assertTrue(chunks.isEmpty());
        assertFalse(failed.getMessage().contains("private"));
    }

    @Test
    void reportsPostOutputFailureAndLeavesToolArgumentsUntouched() {
        var chunks = new ArrayList<String>();
        String delta = "{\"type\":\"response.function_call_arguments.delta\",\"delta\":\"{\\\"error\\\":true}\"}";
        String wire = "event: response.function_call_arguments.delta\ndata: " + delta +
                "\n\nevent: response.failed\ndata: {\"response\":{\"error\":{\"code\":\"server_error\"}}}\n\n";
        var failed = assertThrows(UpstreamHttpException.class,
                () -> BaseHttpAdaptor.readStream(new BufferedReader(new StringReader(wire)), REQUEST_ID, StreamFormat.RESPONSES, chunks::add));
        assertEquals(List.of(delta), chunks);
        assertEquals(500, failed.status());
        assertEquals("server_error", failed.errorCode());
    }

    @Test
    void passesChatToolDeltasAndCumulativeUsageThroughExactlyOnce() throws IOException {
        var chunks = new ArrayList<String>();
        String call = "{\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"name\":\"lookup\"}}]}}]}";
        String usage = "{\"choices\":[],\"usage\":{\"total_tokens\":27}}";
        String wire = "data: " + call + "\n\ndata: " + usage + "\n\ndata: [DONE]\n\n";
        BaseHttpAdaptor.readStream(new BufferedReader(new StringReader(wire)), REQUEST_ID, StreamFormat.CHAT, chunks::add);
        assertEquals(List.of(call, usage), chunks);
        assertThrows(IOException.class, () -> BaseHttpAdaptor.readStream(
                new BufferedReader(new StringReader("data: [DONE]\n\n")), REQUEST_ID, StreamFormat.CHAT, chunks::add));
    }

    @Test
    void distinguishesChatFinishFromPrematureEof() throws IOException {
        String partial = "data: {\"choices\":[{\"delta\":{\"content\":\"ok\"},\"finish_reason\":null}]}\n\n";
        String finish = "data: {\"choices\":[{\"finish_reason\":\"tool_calls\"}]}\n\n";
        StreamFormat chat = StreamFormat.forPath("/v1/chat/completions", null);
        var error = assertThrows(UpstreamHttpException.class, () -> consume(chat, partial));
        assertEquals(502, error.status());
        assertEquals("upstream_stream_interrupted", error.errorCode());
        assertEquals(REQUEST_ID, error.requestId());
        assertEquals(2, consume(chat, partial + finish).size());
        StreamFormat multiple = StreamFormat.forPath("/v1/chat/completions", 2);
        assertThrows(UpstreamHttpException.class, () -> consume(multiple, partial + finish));
        assertEquals(2, consume(multiple, partial + finish + "data: [DONE]\n\n").size());
    }

    @Test
    void validatesResponsesByTopLevelTerminalTypeRatherThanGeneratedText() throws IOException {
        var format = StreamFormat.forPath("/v1/responses", null);
        String delta = "data: {\"type\":\"response.output_text.delta\",\"delta\":\"response.completed\"}\n\n";
        assertThrows(UpstreamHttpException.class, () -> consume(format, delta));
        assertThrows(UpstreamHttpException.class, () -> consume(format, delta + "data: [DONE]\n\n"));
        for (String type : List.of("response.completed", "response.incomplete")) {
            String terminal = "event: " + type + "\ndata: {\"type\":\"" + type + "\"}\n\n";
            assertEquals(2, consume(format, delta + terminal).size());
        }
    }

    @Test
    void messagesRequireMessageStopWhileOtherUpstreamFormatsKeepTheirOwnTermination() throws IOException {
        var messages = StreamFormat.forPath("/v1/messages", null);
        String block = "data: {\"type\":\"content_block_stop\"}\n\n";
        assertThrows(UpstreamHttpException.class, () -> consume(messages, block));
        assertEquals(2, consume(messages, block + "data: {\"type\":\"message_stop\"}\n\n").size());
        assertEquals(1, consume(StreamFormat.forPath("/v1beta/models/test:generateContent", null),
                "data: {\"candidates\":[]}\n\n").size());
    }

    private static List<String> consume(StreamFormat format, String data) throws IOException {
        var chunks = new ArrayList<String>();
        BaseHttpAdaptor.readStream(new BufferedReader(new StringReader(data)), REQUEST_ID, format, chunks::add);
        return chunks;
    }
}
