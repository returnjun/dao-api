package daoha.top.domain.security.service;

import com.google.re2j.Pattern;
import com.google.re2j.PatternSyntaxException;
import daoha.top.domain.security.model.entity.SecurityCustomRuleEntity;

import java.util.Set;

/** 写入和执行共用同一套校验与编译规则，错误信息不得携带用户的模式或关键词。 */
public final class SecurityRuleValidator {
    private static final Set<String> SEVERITIES = Set.of("info", "low", "medium", "high", "critical");
    private static final Set<String> ACTIONS = Set.of("allow", "warn", "redact", "block");
    private static final Pattern GROUP_REPEAT = Pattern.compile("\\)\\{[0-9]");

    private SecurityRuleValidator() {}

    public static void validateBuiltin(Integer enabled, String severity) {
        if (enabled == null && severity == null) {
            throw new IllegalArgumentException("请提供启用状态或严重级别");
        }
        if (enabled != null) validateEnabled(enabled);
        if (severity != null) validateSeverity(severity);
    }

    public static void validateCustom(SecurityCustomRuleEntity rule) {
        compileCustom(rule);
        if (rule.getAction() == null) rule.setAction("warn");
    }

    public static Pattern compileCustom(SecurityCustomRuleEntity rule) {
        if (rule == null) throw new IllegalArgumentException("缺少规则");
        if (rule.getName() == null || rule.getName().isBlank() || rule.getName().length() > 128) {
            throw new IllegalArgumentException("规则名称长度应为 1 至 128 个字符");
        }
        if (rule.getDescription() != null && rule.getDescription().length() > 1000) {
            throw new IllegalArgumentException("规则说明不能超过 1000 个字符");
        }
        validateSeverity(rule.getSeverity());
        validateEnabled(rule.getEnabled());
        if (rule.getAction() != null && !ACTIONS.contains(rule.getAction())) {
            throw new IllegalArgumentException("不支持的规则动作");
        }
        String expression = rule.getPattern();
        if (expression == null || expression.isBlank() || expression.length() > 512) {
            throw new IllegalArgumentException("匹配内容长度应为 1 至 512 个字符");
        }
        if ("keyword".equals(rule.getCategory())) {
            return Pattern.compile(Pattern.quote(expression), Pattern.CASE_INSENSITIVE);
        }
        if (!"regex".equals(rule.getCategory())) throw new IllegalArgumentException("规则类型应为 keyword 或 regex");
        // RE2/J 会在编译时展开计数重复。禁用整组计数重复，防止嵌套展开耗尽内存。
        if (GROUP_REPEAT.matcher(expression).find()) {
            throw new IllegalArgumentException("不支持对分组使用计数重复");
        }
        try {
            Pattern compiled = Pattern.compile(expression);
            if (compiled.programSize() > 2048) throw new IllegalArgumentException("正则表达式过于复杂");
            if (compiled.matches("")) throw new IllegalArgumentException("正则表达式不能匹配空字符串");
            return compiled;
        } catch (PatternSyntaxException e) {
            throw new IllegalArgumentException("正则表达式不符合 RE2 语法");
        }
    }

    private static void validateSeverity(String severity) {
        if (severity == null || !SEVERITIES.contains(severity)) throw new IllegalArgumentException("无效的严重级别");
    }

    private static void validateEnabled(Integer enabled) {
        if (enabled == null || (enabled != 0 && enabled != 1)) {
            throw new IllegalArgumentException("启用状态应为 0 或 1");
        }
    }
}
