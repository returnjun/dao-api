package daoha.top.cases.security;

import com.alibaba.fastjson.JSON;
import daoha.top.domain.log.model.entity.RequestLogEntity;
import daoha.top.domain.security.model.entity.SecurityCustomRuleEntity;
import daoha.top.domain.security.model.valobj.SecuritySettings;
import daoha.top.domain.security.service.scanner.*;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GatewayAuditTest {
    private final SecurityScanner scanner = new SecurityScanner(new CredentialScanner(), new PathScanner(),
            new UnicodeScanner(), new NetworkScanner(), new ToolRiskScanner(), new TrackingScanner());

    private GatewayAudit begin(String mode, boolean enabled) {
        return begin(mode, enabled, false);
    }

    private GatewayAudit begin(String mode, boolean enabled, boolean logContent) {
        var settings = SecuritySettings.builder().mode(mode).enabled(enabled).redactSecrets(true).logContent(logContent)
                .scanResponse(true).blockOnCritical(true).build();
        var rule = SecurityCustomRuleEntity.builder().name("项目编号").enabled(1).id("abc")
                .severity("high").category("keyword").action("redact").pattern("内部编号").build();
        return new GatewayAudit(scanner, new SecurityPolicyService.Snapshot(
                settings, scanner.builtinRules(), List.of(rule), System.nanoTime()));
    }

    @Test
    void logProtectionAlsoCoversMetadataAndIsIndependentOfForwardingMode() {
        String input = "{\"messages\":[{\"content\":\"内部编号\"}],\"password\":\"sensitive-value\"}";
        for (boolean enabled : List.of(true, false)) {
            var metadataOnly = begin("audit", enabled);
            var entry = RequestLogEntity.builder().model("内部编号").upstreamModel("plain").build();
            metadataOnly.prepareLog(entry, input, input);
            assertEquals("[REDACTED]", entry.getModel());
            assertEquals("plain", entry.getUpstreamModel());
            assertNull(entry.getRequestBody());
            assertNull(entry.getResponseChoices());
            var diagnostic = begin("audit", enabled, true);
            diagnostic.prepareLog(entry, input, input);
            assertFalse(entry.getRequestBody().contains("内部编号"));
            assertFalse(entry.getRequestBody().contains("sensitive-value"));
            assertEquals(entry.getRequestBody(), entry.getResponseChoices());
            entry.setStream(true);
            diagnostic.prepareLog(entry, "a".repeat(65537), input);
            assertNull(entry.getRequestBody());
            assertNull(entry.getResponseChoices());
        }
    }

    @Test
    void rejectionNeverRetainsTheOriginalBodyEvenWithDiagnosticsEnabled() {
        var audit = begin("block", true, true);
        String request = "{\"model\":\"ordinary\",\"input\":\"内部编号\"}";
        audit.inspectRequest(JSON.parseObject(request));
        var log = RequestLogEntity.builder().build();
        audit.prepareLog(log, request, request);
        assertEquals("Block", log.getSecurityAction());
        assertNull(log.getRequestBody());
        assertNull(log.getResponseChoices());
    }

    @Test
    void requestAndResponseUseTheSameSnapshotAndOnlyCleanContentCanEnterCache() {
        var audit = begin("redact", true);
        var request = JSON.parseObject("""
            {"model":"test","messages":[{"content":"内部编号"}],"stream":false}
            """);
        var output = audit.inspectRequest(request);
        assertEquals("[REDACTED]", output.getJSONArray("messages").getJSONObject(0).getString("content"));
        assertEquals("test", output.getString("model"));
        assertFalse(output.getBooleanValue("stream"));
        assertEquals("[REDACTED]", audit.inspectResponse("内部编号"));
        assertEquals(List.of("request", "response"), audit.findings().stream().map(f -> f.getPhase()).toList());
        assertFalse(audit.denied());
        assertFalse(audit.cacheable(output.toJSONString()));
    }

    @Test
    void aRuleMustNeverChangeTheAuthorizedModel() {
        var audit = begin("redact", true);
        var request = JSON.parseObject("{\"model\":\"内部编号\"}");
        assertEquals("内部编号", audit.inspectRequest(request).getString("model"));
        assertTrue(audit.denied());
        assertEquals("block", audit.findings().get(0).getAction());
    }

    @Test
    void disabledScanningDoesNotAllowStoringCredentials() {
        var audit = begin("audit", false);
        assertTrue(audit.cacheable("hello"));
        assertFalse(audit.cacheable("password=hidden"));
        assertFalse(audit.cacheable("内部编号"));
        assertFalse(audit.cacheable("a".repeat(65537)));
    }

    @Test
    void streamingReassemblesSplitContentAndDoesNotClaimRetroactiveBlocking() {
        var audit = begin("block", true);
        var stream = new StreamAuditBuffer();
        stream.accept("{\"choices\":[{\"delta\":{\"content\":\"内部\"}}]}");
        stream.accept("{\"choices\":[{\"delta\":{\"content\":\"编号\"}}]}");
        audit.auditStream(stream);
        assertFalse(audit.denied());
        assertEquals("response", audit.findings().get(0).getPhase());
        assertEquals("allow", audit.findings().get(0).getAction());
        assertEquals("[REDACTED]", audit.findings().get(0).getEvidenceMasked());
    }

    @Test
    void interleavedChoicesAndToolCallsAreScannedIndependently() {
        var audit = begin("block", true);
        var stream = new StreamAuditBuffer();
        stream.accept("""
                {"choices":[{"index":0,"delta":{"content":"内部"}},{"index":1,"delta":{"content":"文本"}}]}
                """);
        stream.accept("""
                {"choices":[{"index":0,"delta":{"reasoning_content":"步骤","content":"编号"}}]}
                """);
        stream.accept("""
                {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"function":{"arguments":"内部"}},
                                                          {"index":1,"function":{"arguments":"其他"}}]}}]}
                """);
        stream.accept("""
                {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"function":{"arguments":"编号"}}]}}]}
                """);
        audit.auditStream(stream);
        assertEquals(2, audit.findings().size());
        assertFalse(audit.denied());
    }

    @Test
    void neverInventsAHitByJoiningTextFromDifferentChoices() {
        var audit = begin("audit", true);
        var stream = new StreamAuditBuffer();
        stream.accept("""
                {"choices":[{"index":0,"delta":{"content":"内部"}},{"index":1,"delta":{"content":"编号"}}]}
                """);
        audit.auditStream(stream);
        assertTrue(audit.findings().isEmpty());
    }

    @Test
    void responsesLifecycleEventsDoNotMarkCompleteStreamsAsPartial() {
        var audit = begin("audit", true);
        var stream = new StreamAuditBuffer();
        stream.accept("""
                {"type":"response.created","response":{"output":[]}}
                """);
        stream.accept("""
                {"type":"response.output_text.delta","output_index":0,"content_index":0,"delta":"内部"}
                """);
        stream.accept("""
                {"type":"response.output_text.delta","output_index":1,"content_index":0,"delta":"其他"}
                """);
        stream.accept("""
                {"type":"response.output_text.delta","output_index":0,"content_index":0,"delta":"编号"}
                """);
        stream.accept("""
                {"type":"response.completed","response":{"output":[]}}
                """);
        assertFalse(stream.partial());
        audit.auditStream(stream);
        assertEquals(1, audit.findings().size());
    }

    @Test
    void streamAuditBoundsMemoryForResponsesAndToolArguments() {
        var stream = new StreamAuditBuffer();
        stream.accept("{\"type\":\"response.output_text.delta\",\"delta\":\"a\"}");
        stream.accept("{\"delta\":{\"partial_json\":\"b\"}}");
        stream.accept("{\"choices\":[{\"delta\":{\"tool_calls\":[{\"function\":{\"arguments\":\"c\"}}]}}]}");
        assertEquals(List.of("a", "b", "c"), JSON.parseArray(stream.scanBody(), String.class));
        stream.accept("{\"delta\":\"" + "d".repeat(65536) + "\"}");
        assertTrue(stream.partial());
        assertEquals(65536, JSON.parseArray(stream.scanBody(), String.class).stream().mapToInt(String::length).sum());
    }
}
