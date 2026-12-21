package daoha.top.trigger.filter;

import org.springframework.web.method.HandlerMethod;

/** 根据 Spring 已解析的处理器确定动作，不持久化客户端传入的 URL、请求参数或用户名。 */
final class AuditOperations {
    private AuditOperations() {}

    static String action(Object handler, String verb) {
        if (!(handler instanceof HandlerMethod method)) return null;
        String operation = method.getBeanType().getSimpleName() + "." + method.getMethod().getName();
        return switch (operation) {
            case "LoginController.login" -> "LOGIN";
            case "LoginController.guest" -> "GUEST_LOGIN";
            case "LoginController.logout" -> "LOGOUT";
            case "ChannelController.list" -> "CHANNEL_LIST";
            case "ChannelController.get" -> "CHANNEL_READ";
            case "ChannelController.create" -> "CHANNEL_CREATE";
            case "ChannelController.update" -> "CHANNEL_UPDATE";
            case "ChannelController.delete" -> "CHANNEL_DELETE";
            case "ChannelController.toggleStatus" -> "CHANNEL_STATUS";
            case "ChannelController.syncModels" -> "CHANNEL_SYNC";
            case "ChannelController.discoverModels" -> "CHANNEL_DISCOVER";
            case "ChannelController.listKeys" -> "CHANNEL_KEY_LIST";
            case "ChannelController.createKey" -> "CHANNEL_KEY_CREATE";
            case "ChannelController.updateKey" -> "CHANNEL_KEY_UPDATE";
            case "ChannelController.deleteKey" -> "CHANNEL_KEY_DELETE";
            case "ChannelController.importChannels" -> "CHANNEL_IMPORT";
            case "ChannelController.export" -> "CHANNEL_EXPORT";
            case "ChannelController.test" -> "CHANNEL_TEST";
            case "ChannelController.probeAll" -> "CHANNEL_PROBE_ALL";
            case "ApiKeyController.list" -> "API_KEY_LIST";
            case "ApiKeyController.get" -> "API_KEY_READ";
            case "ApiKeyController.create" -> "API_KEY_CREATE";
            case "ApiKeyController.update" -> "API_KEY_UPDATE";
            case "ApiKeyController.delete" -> "API_KEY_DELETE";
            case "ApiKeyController.saveModelPrice" -> "MODEL_PRICE_UPDATE";
            case "SecurityController.saveSettings" -> "SECURITY_SETTINGS_UPDATE";
            case "SecurityController.listCustomRules" -> "CUSTOM_RULE_LIST";
            case "SecurityController.updateBuiltinRule" -> "BUILTIN_RULE_UPDATE";
            case "SecurityController.createCustomRule" -> "CUSTOM_RULE_CREATE";
            case "SecurityController.updateCustomRule" -> "CUSTOM_RULE_UPDATE";
            case "SecurityController.deleteCustomRule" -> "CUSTOM_RULE_DELETE";
            case "SecurityController.listFindings", "SecurityController.getFindingsByLogId" -> "FINDINGS_READ";
            case "DashboardController.logs" -> "LOG_LIST";
            case "DashboardController.getLog" -> "LOG_READ";
            case "DashboardController.deleteLog" -> "LOG_DELETE";
            case "DashboardController.deleteAllLogs" -> "LOG_DELETE_ALL";
            case "SemanticCacheController.list" -> "CACHE_READ";
            case "SemanticCacheController.clear" -> "CACHE_CLEAR";
            case "PromptTemplateController.create" -> "TEMPLATE_CREATE";
            case "PromptTemplateController.update" -> "TEMPLATE_UPDATE";
            case "PromptTemplateController.delete" -> "TEMPLATE_DELETE";
            case "PromptTemplateController.render" -> "TEMPLATE_RENDER";
            case "ModelTestController.test", "ModelTestController.testChannelModel",
                    "GatewayController.testModel" -> "MODEL_TEST";
            default -> method.getBeanType().getPackageName().endsWith(".http.admin")
                    && !"GET".equals(verb) && !"HEAD".equals(verb) && !"OPTIONS".equals(verb) ? "ADMIN_WRITE" : null;
        };
    }

    /** 仅允许服务端定义的拒绝原因进入审计表。 */
    static String denialAction(String reason) {
        return switch (reason) {
            case "KEY_MISSING", "KEY_INVALID", "KEY_DISABLED", "KEY_EXPIRED", "KEY_EXPIRY_INVALID" -> "API_KEY_AUTH";
            case "GUEST_FORBIDDEN", "SESSION_REQUIRED", "NETWORK_FORBIDDEN", "MODEL_FORBIDDEN", "CHANNEL_FORBIDDEN" -> "AUTHORIZATION";
            case "BUDGET_EXCEEDED", "BUDGET_DENIED", "BUDGET_UNSUPPORTED",
                    "MODEL_PRICE_MISSING", "BILLING_UNAVAILABLE" -> "BUDGET";
            case "LOGIN_RATE_LIMIT" -> "LOGIN";
            case "QUOTA_EXCEEDED", "RATE_LIMIT", "SECURITY_BLOCKED", "SECURITY_UNAVAILABLE",
                    "INPUT_LIMIT", "CONCURRENCY_LIMIT" -> reason;
            default -> null;
        };
    }
}
