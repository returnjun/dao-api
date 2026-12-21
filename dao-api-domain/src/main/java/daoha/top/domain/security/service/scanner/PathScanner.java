package daoha.top.domain.security.service.scanner;

import java.util.List;

import static daoha.top.domain.security.service.scanner.ScanRule.builtin;

public class PathScanner implements ISubScanner {
    private static final List<ScanRule> RULES = List.of(
            path("path_env_file", "环境变量文件", "\\.env\\b"),
            path("path_env_variant", "环境专用变量文件", "\\.env\\.(local|production|development)"),
            path("path_ssh_dir", "SSH 配置目录", "~/\\.ssh/"),
            path("path_ssh_key", "SSH 密钥或配置", "/\\.ssh/(id_rsa|id_ed25519|config)"),
            path("path_aws_dir", "AWS 配置目录", "~/\\.aws/"),
            path("path_aws_credentials", "AWS 凭证文件", "/\\.aws/credentials"),
            path("path_system_passwd", "系统用户文件", "/etc/passwd"),
            path("path_system_shadow", "系统密码文件", "/etc/shadow"),
            path("path_system_hosts", "主机名配置", "/etc/hosts"),
            path("path_mysql", "MySQL 数据目录", "/var/lib/mysql/"),
            path("path_postgresql", "PostgreSQL 数据目录", "/var/lib/postgresql/")
    );

    private static ScanRule path(String id, String name, String regex) {
        return builtin("path", id, name, "引用了" + name + "的路径。", regex, "high");
    }

    @Override
    public List<ScanRule> rules() {
        return RULES;
    }
}
