package daoha.top.cases.security;

import daoha.top.api.dto.SecuritySettingsDTO;
import daoha.top.domain.security.adapter.repository.ISecurityRepository;
import daoha.top.domain.security.model.entity.SecurityBuiltinRuleEntity;
import daoha.top.domain.security.model.entity.SecurityCustomRuleEntity;
import daoha.top.domain.security.model.valobj.SecuritySettings;
import daoha.top.domain.security.service.ISecurityScanner;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class SecurityPolicyService {
    private final ISecurityRepository repository;
    private final ISecurityScanner scanner;
    private final SecuritySettings defaults;
    private volatile Snapshot cached;

    // 每个请求只获取一次快照。本进程写入后立即失效，其他节点最多缓存两秒。
    record Snapshot(SecuritySettings settings, List<SecurityBuiltinRuleEntity> builtin,
                    List<SecurityCustomRuleEntity> custom, long loaded) {}

    @PostConstruct
    void register() {
        validate(defaults);
        repository.initializePolicy(defaults);
        scanner.builtinRules().forEach(repository::registerBuiltin);
    }

    public GatewayAudit begin() {
        Snapshot current = cached;
        if (current == null || expired(current)) current = reload();
        return new GatewayAudit(scanner, current);
    }

    private boolean expired(Snapshot value) {
        return System.nanoTime() - value.loaded() >= TimeUnit.SECONDS.toNanos(2);
    }

    private synchronized Snapshot reload() {
        if (cached == null || expired(cached)) {
            var settings = repository.readPolicy();
            validate(settings);
            cached = new Snapshot(settings, repository.getAllBuiltinRules(),
                    repository.getAllCustomRules(), System.nanoTime());
        }
        return cached;
    }

    synchronized void invalidate() { cached = null; }

    SecuritySettingsDTO settings() {
        SecuritySettings s = repository.readPolicy();
        return new SecuritySettingsDTO(s.isEnabled(), s.getMode(), s.isScanUnicode(), s.isScanTools(),
                s.isScanNetwork(), s.isScanResponse(), s.isRedactSecrets(), s.isBlockOnCritical(),
                s.isLogContent(), s.getRetentionDays(), s.getVersion());
    }

    SecuritySettingsDTO save(SecuritySettingsDTO v) {
        if (v.enabled() == null || v.scanUnicode() == null || v.scanTools() == null || v.scanNetwork() == null
                || v.scanResponse() == null || v.redactSecrets() == null || v.blockOnCritical() == null
                || v.logContent() == null || v.retentionDays() == null || v.version() == null) {
            throw new IllegalArgumentException("请提交完整的策略及版本号");
        }
        var settings = SecuritySettings.builder().enabled(v.enabled()).mode(v.mode()).scanUnicode(v.scanUnicode())
                .scanTools(v.scanTools()).scanNetwork(v.scanNetwork()).scanResponse(v.scanResponse())
                .redactSecrets(v.redactSecrets()).blockOnCritical(v.blockOnCritical()).logContent(v.logContent())
                .retentionDays(v.retentionDays()).version(v.version()).build();
        validate(settings);
        if (repository.savePolicy(settings) != 1) throw new IllegalArgumentException("策略版本已更新，请刷新后重试");
        invalidate();
        return settings();
    }

    private static void validate(SecuritySettings s) {
        if (s == null || s.getMode() == null || !Set.of("audit", "warn", "redact", "block").contains(s.getMode())) {
            throw new IllegalArgumentException("安全模式无效");
        }
        if (s.getRetentionDays() < 1 || s.getRetentionDays() > 365) {
            throw new IllegalArgumentException("正文保留期限为 1 至 365 天");
        }
    }

    @Scheduled(fixedDelayString = "${daoapi.security.cleanup-ms:3600000}", initialDelay = 10000)
    public void expireContent() {
        // 分批清理仅由新版写入的调试正文，保留计费、风险与审计证据。
        try {
            for (int batch = 0; batch < 20 && repository.expireContent() == 1000; batch++) {
                log.debug("Expired a batch of diagnostic content");
            }
        } catch (RuntimeException failure) {
            log.error("Diagnostic retention failed ({})", failure.getClass().getSimpleName());
        }
    }
}
