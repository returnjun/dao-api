package daoha.top.domain.security.service.scanner;

import com.google.re2j.Pattern;
import daoha.top.domain.security.model.entity.SecurityBuiltinRuleEntity;
import daoha.top.domain.security.model.entity.SecurityCustomRuleEntity;
import daoha.top.domain.security.service.SecurityRuleValidator;

import java.util.Set;

/** 一条规则同时提供可展示的元数据和可执行的匹配器。内置匹配器只由代码定义。 */
public record ScanRule(String category, String id, String name, String description,
                       Pattern pattern, String severity, String action, Set<String> fields) {

    static ScanRule builtin(String category, String id, String name, String description,
                            String regex, String severity, String... fields) {
        String action = "credentials".equals(category) || "privacy".equals(category) ? "redact" : "warn";
        return new ScanRule(category, id, name, description, Pattern.compile(regex), severity, action, Set.of(fields));
    }

    static ScanRule custom(SecurityCustomRuleEntity rule) {
        Pattern pattern = SecurityRuleValidator.compileCustom(rule);
        String name = pattern.matcher(rule.getName()).find() ? "自定义安全规则" : rule.getName();
        String action = rule.getAction() == null ? "warn" : rule.getAction();
        return new ScanRule(rule.getCategory(), "custom_" + rule.getId(), name,
                "自定义安全规则命中", pattern, rule.getSeverity(), action, Set.of());
    }

    ScanRule withSeverity(String override) {
        if (override == null || override.equals(severity)) return this;
        SecurityRuleValidator.validateBuiltin(null, override);
        return new ScanRule(category, id, name, description, pattern, override, action, fields);
    }

    SecurityBuiltinRuleEntity descriptor() {
        return SecurityBuiltinRuleEntity.builder().id(id).ruleId(id).name(name).description(description)
                .category(category).pattern(pattern.pattern()).severity(severity).action(action).enabled(1).build();
    }
}
