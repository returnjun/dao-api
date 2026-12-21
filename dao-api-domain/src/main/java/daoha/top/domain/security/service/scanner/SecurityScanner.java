package daoha.top.domain.security.service.scanner;

import daoha.top.domain.security.model.entity.SecurityBuiltinRuleEntity;
import daoha.top.domain.security.model.entity.SecurityCustomRuleEntity;
import daoha.top.domain.security.model.entity.SecurityScanResultEntity;
import daoha.top.domain.security.model.valobj.SecuritySettings;
import daoha.top.domain.security.service.ISecurityScanner;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** 无状态扫描器。每次扫描只使用本次请求传入的规则和设置。 */
public class SecurityScanner implements ISecurityScanner {
    static final String MASK = "[REDACTED]";
    private final List<ScanRule> definitions;

    public SecurityScanner(CredentialScanner credentialScanner, PathScanner pathScanner,
                           UnicodeScanner unicodeScanner, NetworkScanner networkScanner,
                           ToolRiskScanner toolRiskScanner, TrackingScanner trackingScanner) {
        definitions = Stream.of(credentialScanner, pathScanner, unicodeScanner, networkScanner,
                toolRiskScanner, trackingScanner).flatMap(scanner -> scanner.rules().stream()).toList();
    }

    @Override
    public List<SecurityBuiltinRuleEntity> builtinRules() {
        return definitions.stream().map(ScanRule::descriptor).toList();
    }

    @Override
    public SecurityScanResultEntity scan(String body, String phase, SecuritySettings settings) {
        return scan(body, phase, settings, List.of(), List.of());
    }

    @Override
    public SecurityScanResultEntity scan(String body, String phase, SecuritySettings settings,
                                         List<SecurityBuiltinRuleEntity> builtin, List<SecurityCustomRuleEntity> custom) {
        if (!"request".equals(phase) && !"response".equals(phase)) {
            throw new IllegalArgumentException("扫描阶段必须为 request 或 response");
        }
        if (!settings.isEnabled() || body == null || body.isBlank()
                || ("response".equals(phase) && !settings.isScanResponse())) {
            return new ScanSession(List.of(), phase, settings).result(null);
        }
        Map<String, SecurityBuiltinRuleEntity> overrides = new HashMap<>();
        for (var rule : builtin) overrides.put(rule.getRuleId(), rule);
        List<ScanRule> active = new ArrayList<>();
        for (var rule : definitions) {
            if (!enabled(rule.category(), phase, settings)) continue;
            var override = overrides.get(rule.id());
            if (override == null) active.add(rule);
            else if (!Integer.valueOf(0).equals(override.getEnabled())) {
                active.add(rule.withSeverity(override.getSeverity()));
            }
        }
        addCustomRules(active, custom);
        ScanSession session = new ScanSession(active, phase, settings);
        String sanitizedBody = BodyScanner.scan(body, session);
        return session.result(sanitizedBody);
    }

    @Override
    public String sanitizeForLog(String body, List<SecurityCustomRuleEntity> custom) {
        if (body == null || body.isBlank()) return body;
        List<ScanRule> rules = new ArrayList<>(definitions);
        addCustomRules(rules, custom);
        String sanitized = BodyScanner.scan(body, ScanSession.forLog(rules));
        return sanitized == null ? body : sanitized;
    }

    private static void addCustomRules(List<ScanRule> rules, List<SecurityCustomRuleEntity> custom) {
        for (var rule : custom) {
            if (Integer.valueOf(1).equals(rule.getEnabled())) rules.add(ScanRule.custom(rule));
        }
    }

    private static boolean enabled(String category, String phase, SecuritySettings settings) {
        return switch (category) {
            case "unicode" -> settings.isScanUnicode();
            case "tool_risk" -> settings.isScanTools();
            case "network" -> settings.isScanNetwork();
            case "tracking", "fingerprint" -> "response".equals(phase);
            default -> true;
        };
    }

    public static String maskEvidence(String evidence) {
        return evidence == null || evidence.isEmpty() ? "" : MASK;
    }

    public static String hashEvidence(String evidence) {
        if (evidence == null || evidence.isEmpty()) return "";
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(evidence.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("无法计算证据摘要");
        }
    }
}
