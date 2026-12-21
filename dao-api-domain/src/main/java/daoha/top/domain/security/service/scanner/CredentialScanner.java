package daoha.top.domain.security.service.scanner;

import java.util.List;

import static daoha.top.domain.security.service.scanner.ScanRule.builtin;

public class CredentialScanner implements ISubScanner {
    // 同时处理自然文本赋值和字符串内嵌的 JSON。结构化字段由同一规则直接匹配整个值。
    private static final String VALUE = "[\"']?\\s*[:=]\\s*(?:\"(?:\\\\.|[^\"\\\\])*(?:\"|$)|"
            + "'(?:\\\\.|[^'\\\\])*(?:'|$)|[^\\s,;}\\]]+)";
    private static final String KEY_END = "(?s:.*?)(?:-----END (?:[A-Z0-9 ]+ )?PRIVATE KEY-----|\\z)";

    private static final List<ScanRule> RULES = List.of(
            builtin("credentials", "credential_apikey_openai", "OpenAI API 密钥", "发现 sk- 前缀的 API 密钥。",
                    "sk-[a-zA-Z0-9_-]{20,}", "high"),
            builtin("credentials", "credential_apikey_generic", "通用 API 密钥", "发现 key- 前缀的 API 密钥。",
                    "key-[a-zA-Z0-9_-]{20,}", "high"),
            builtin("credentials", "credential_apikey_google", "Google API 密钥", "发现 Google API 密钥。",
                    "AIza[a-zA-Z0-9_-]{35,}", "high"),
            builtin("credentials", "credential_private_key", "PEM 私钥", "发现 PEM 私钥内容。",
                    "-----BEGIN (?:EC |DSA |OPENSSH |ENCRYPTED |PGP )?PRIVATE KEY-----" + KEY_END, "critical"),
            builtin("credentials", "credential_private_key_rsa", "RSA 私钥", "发现 RSA 私钥内容。",
                    "-----BEGIN RSA PRIVATE KEY-----" + KEY_END, "critical"),
            builtin("credentials", "credential_jwt", "JWT 令牌", "发现 JWT 认证令牌。",
                    "eyJ[a-zA-Z0-9_-]+\\.eyJ[a-zA-Z0-9_-]+\\.[a-zA-Z0-9_-]+", "high"),
            builtin("credentials", "credential_aws_access", "AWS 访问密钥 ID", "发现 AWS 访问密钥 ID。",
                    "(?:AKIA|ASIA)[0-9A-Z]{16}", "critical"),
            builtin("credentials", "credential_aws_secret", "AWS 访问密钥", "发现 AWS 访问密钥内容。",
                    "(?i)\\baws[_-]?secret[_-]?access[_-]?key(?:" + VALUE + ")?", "critical", "awssecretaccesskey"),
            builtin("credentials", "credential_github_pat", "GitHub 个人访问令牌", "发现 GitHub 个人访问令牌。",
                    "ghp_[a-zA-Z0-9]{36,}", "critical"),
            builtin("credentials", "credential_github_pat_v2", "GitHub 细粒度令牌", "发现 GitHub 细粒度访问令牌。",
                    "github_pat_[a-zA-Z0-9_]+", "critical"),
            builtin("credentials", "credential_slack_token", "Slack 令牌", "发现 Slack 访问令牌。",
                    "xox[baprs]-[a-zA-Z0-9-]+", "high"),
            builtin("credentials", "credential_password", "明文密码", "发现密码赋值。",
                    "(?i)\\b(?:password|passwd|pwd)" + VALUE, "high", "password", "passwd", "pwd"),
            builtin("credentials", "credential_token", "明文令牌", "发现令牌赋值。",
                    "(?i)\\b(?:(?:access|refresh|auth|id|api)[_-]?)?token" + VALUE, "high",
                    "token", "accesstoken", "refreshtoken", "authtoken", "idtoken", "apitoken"),
            builtin("credentials", "credential_secret", "明文密钥", "发现密钥赋值。",
                    "(?i)\\b(?:secret(?:[_-]?key)?|client[_-]?secret|api[_-]?key|private[_-]?key)" + VALUE, "high",
                    "secret", "secretkey", "clientsecret", "apikey", "privatekey"),
            builtin("credentials", "credential_authorization", "身份授权凭证", "发现身份授权凭证。",
                    "(?i)\\b(?:Bearer|authorization[\"']?\\s*[:=]\\s*[\"']?Basic)\\s+[a-zA-Z0-9._+/~=-]+",
                    "high", "authorization", "proxyauthorization"),
            builtin("privacy", "privacy_email", "电子邮箱", "发现电子邮箱地址。",
                    "(?i)[a-z0-9.!#$%&'*+/=?^_\u0060{|}~-]+@[a-z0-9.-]+\\.[a-z]{2,}", "medium"),
            builtin("privacy", "privacy_mobile_cn", "手机号码", "发现中国大陆手机号码格式的内容。",
                    "(?:\\+86[ -]?|\\b86[ -]?|\\b)1[3-9][0-9]{9}\\b", "medium"),
            builtin("privacy", "privacy_identity_cn", "居民身份证号码", "发现居民身份证号码格式的内容。",
                    "\\b[1-9][0-9]{5}(?:19|20)[0-9]{2}(?:0[1-9]|1[0-2])(?:[0-2][0-9]|3[01])[0-9]{3}[0-9Xx]\\b", "high")
    );

    @Override
    public List<ScanRule> rules() {
        return RULES;
    }
}
