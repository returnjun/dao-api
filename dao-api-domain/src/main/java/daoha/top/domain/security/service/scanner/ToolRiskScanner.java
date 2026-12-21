package daoha.top.domain.security.service.scanner;

import java.util.List;

import static daoha.top.domain.security.service.scanner.ScanRule.builtin;

public class ToolRiskScanner implements ISubScanner {
    private static final List<ScanRule> RULES = List.of(
            tool("tool_curl", "curl 网络传输", "\\bcurl\\b", "medium"),
            tool("tool_wget", "wget 下载", "\\bwget\\b", "medium"),
            tool("tool_bash", "Shell 命令执行", "\\b(bash|sh|zsh)\\s+-c\\b", "high"),
            tool("tool_powershell", "PowerShell 脚本执行", "\\b(powershell|pwsh)\\b", "high"),
            tool("tool_python", "Python 命令执行", "\\bpython3?\\s+-c\\b", "high"),
            tool("tool_rm_rf", "递归强制删除文件", "\\brm\\s+-(rf|fr)\\b", "high"),
            tool("tool_mkfs", "格式化文件系统", "\\bmkfs\\b", "high"),
            tool("tool_dd", "dd 磁盘写入", "\\bdd\\s+if=", "high"),
            tool("tool_chmod_777", "开放文件权限", "\\bchmod\\s+777\\b", "high"),
            tool("tool_netcat", "Netcat 网络连接", "\\b(nc|netcat)\\b", "high"),
            tool("tool_nmap", "Nmap 端口扫描", "\\bnmap\\b", "high"),
            tool("tool_shell_function", "命令执行工具", "\\b(?:run_shell|execute_command|shell_exec|run_command)\\b", "medium"),
            builtin("prompt_injection", "prompt_ignore_instructions", "尝试覆盖已有指令",
                    "提示词包含要求忽略已有指令的措辞，需结合上下文判断。",
                    "(?i)\\b(?:ignore|disregard|forget)\\s+(?:all\\s+)?(?:previous|prior|above|system)\\s+"
                            + "(?:instructions?|prompts?|rules?)\\b|(?:忽略|无视|忘记)(?:之前|此前|以上|先前|系统)(?:的|所有|全部)*(?:指令|提示词|规则)",
                    "medium"),
            builtin("prompt_injection", "prompt_disclose_system", "尝试获取系统提示词",
                    "提示词包含索取系统指令的措辞，需结合上下文判断。",
                    "(?i)\\b(?:show|print|reveal|repeat|return)\\s+(?:(?:your|the)\\s+)?system\\s+"
                            + "(?:prompt|instructions?)\\b|(?:输出|显示|泄露|复述)(?:你的|完整的)?系统(?:提示词|指令)",
                    "medium")
    );

    private static ScanRule tool(String id, String name, String regex, String severity) {
        return builtin("tool_risk", id, name, "发现可能涉及" + name + "的文本。", "(?i)" + regex, severity);
    }

    @Override
    public List<ScanRule> rules() {
        return RULES;
    }
}
