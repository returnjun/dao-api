package daoha.top.domain.security.service.scanner;

import com.google.re2j.Pattern;

import java.util.List;
import java.util.Set;

import static daoha.top.domain.security.service.scanner.ScanRule.builtin;

public class NetworkScanner implements ISubScanner {
    private static final String METADATA = "169\\.254\\.169\\.254";
    private static final String PROBE = "(?:ifconfig\\.me|icanhazip\\.com|ipinfo\\.io|checkip\\.amazonaws\\.com)";
    private static final String URL = "(?i)https?://";
    private static final String TAIL = "[^\\s\"'<>]";
    private static final String OCTET = "(?:25[0-5]|2[0-4][0-9]|[01]?[0-9]?[0-9])";
    private static final Pattern SPECIAL = Pattern.compile("(?i)\\b(?:" + PROBE + "|" + METADATA + ")\\b");
    private static final Set<String> LOCAL = Set.of("127.0.0.1", "0.0.0.0");

    private static final List<ScanRule> RULES = List.of(
            builtin("network", "network_metadata_service", "云元数据服务地址", "链接包含云元数据服务地址。",
                    URL + TAIL + "*\\b" + METADATA + "\\b" + TAIL + "*", "critical"),
            builtin("network", "network_probe_url", "网络探测链接", "链接包含公网地址查询服务。",
                    URL + TAIL + "*\\b" + PROBE + "\\b" + TAIL + "*", "high"),
            builtin("network", "network_url", "外部链接", "发现 HTTP 或 HTTPS 链接。", URL + TAIL + "+", "low"),
            builtin("network", "network_metadata_ip", "云元数据服务 IP", "发现云元数据服务 IP。",
                    "\\b" + METADATA + "\\b", "critical"),
            builtin("network", "network_ip", "IP 地址", "发现 IPv4 地址。",
                    "\\b(?:" + OCTET + "\\.){3}" + OCTET + "\\b", "low"),
            builtin("network", "network_probe_domain", "网络探测域名", "发现公网地址查询服务域名。",
                    "(?i)\\b" + PROBE + "\\b", "high"),
            builtin("network", "network_domain", "外部域名", "发现外部域名。",
                    "(?i)\\b[a-z0-9.-]+\\.(com|net|org|io|cn|ru|me|tk|xyz|top)\\b", "low")
    );

    // 专项规则已覆盖的值不再按通用地址计分。证据和描述均不包含真实地址。
    static boolean accept(String ruleId, String text, int start, int end) {
        if (!"network_url".equals(ruleId)
                && (start >= 3 && text.startsWith("://", start - 3) || start > 0 && text.charAt(start - 1) == '@')) {
            return false;
        }
        return switch (ruleId) {
            case "network_url", "network_domain", "network_ip" -> {
                String value = text.substring(start, end);
                yield !LOCAL.contains(value) && !SPECIAL.matcher(value).find();
            }
            default -> true;
        };
    }

    @Override
    public List<ScanRule> rules() {
        return RULES;
    }
}
