package daoha.top.infrastructure.adapter.repository;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Repository;
import daoha.top.domain.security.adapter.repository.ISecurityRepository;
import daoha.top.domain.security.model.entity.SecurityBuiltinRuleEntity;
import daoha.top.domain.security.model.entity.SecurityCustomRuleEntity;
import daoha.top.domain.security.model.entity.SecurityFindingEntity;
import daoha.top.infrastructure.dao.ISecurityDao;
import daoha.top.infrastructure.dao.po.SecurityBuiltinRulePO;
import daoha.top.infrastructure.dao.po.SecurityCustomRulePO;
import daoha.top.infrastructure.dao.po.SecurityFindingPO;

import daoha.top.domain.security.model.valobj.SecuritySettings;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
/**
 * @author daohaha
 */

@Slf4j
@Repository
public class SecurityRepository implements ISecurityRepository {

    private final ISecurityDao securityDao;

    public SecurityRepository(ISecurityDao securityDao) {
        this.securityDao = securityDao;
    }

    @Override
    public void initializePolicy(SecuritySettings defaults) { securityDao.initializePolicy(defaults); }

    @Override
    public SecuritySettings readPolicy() { return securityDao.readPolicy(); }

    @Override
    public int savePolicy(SecuritySettings settings) { return securityDao.savePolicy(settings); }

    @Override
    public java.util.Map<String, Long> findingSummary() {
        long total = 0, high = 0, blocked = 0, redacted = 0, warned = 0;
        for (var row : securityDao.findingSummary()) {
            long hits = ((Number) row.get("hits")).longValue();
            total += hits;
            if ("high".equals(row.get("severity")) || "critical".equals(row.get("severity"))) high += hits;
            switch (String.valueOf(row.get("action"))) {
                case "block" -> blocked += hits;
                case "redact", "sanitize" -> redacted += hits;
                case "warn" -> warned += hits;
            }
        }
        return java.util.Map.of("total", total, "high", high, "blocked", blocked, "redacted", redacted, "warned", warned);
    }

    @Override
    public int expireContent() { return securityDao.expireContent(); }

    @Override
    public void registerBuiltin(SecurityBuiltinRuleEntity rule) {
        SecurityBuiltinRulePO po = new SecurityBuiltinRulePO();
        po.setId(rule.getRuleId());
        po.setRuleId(rule.getRuleId());
        po.setCategory(rule.getCategory());
        po.setName(rule.getName());
        po.setSeverity(rule.getSeverity());
        po.setPattern(rule.getPattern());
        po.setDescription(rule.getDescription());
        po.setAction(rule.getAction());
        po.setEnabled(rule.getEnabled());
        securityDao.insertBuiltinRule(po);
    }

    @Override
    public void saveFindings(List<SecurityFindingEntity> findings) {
        if (findings == null || findings.isEmpty()) {
            return;
        }
        List<SecurityFindingPO> poList = findings.stream().map(this::toPO).collect(Collectors.toList());
        securityDao.insertFindings(poList);
    }

    @Override
    public List<SecurityFindingEntity> getFindingsByLogId(String logId) {
        return securityDao.getFindingsByLogId(logId).stream().map(this::toEntity).collect(Collectors.toList());
    }

    // ==================== Builtin Rules ====================

    @Override
    public List<SecurityBuiltinRuleEntity> getAllBuiltinRules() {
        return securityDao.getAllBuiltinRules().stream().map(this::toBuiltinEntity).collect(Collectors.toList());
    }

    @Override
    public boolean updateBuiltinRule(String id, Integer enabled, String severity) {
        return securityDao.updateBuiltinRule(id, enabled, severity) > 0;
    }

    // ==================== Custom Rules ====================

    @Override
    public List<SecurityCustomRuleEntity> getAllCustomRules() {
        return securityDao.getAllCustomRules().stream().map(this::toCustomEntity).collect(Collectors.toList());
    }

    @Override
    public SecurityCustomRuleEntity createCustomRule(SecurityCustomRuleEntity rule) {
        SecurityCustomRulePO po = toCustomPO(rule);
        if (po.getId() == null || po.getId().isEmpty()) {
            po.setId(UUID.randomUUID().toString());
        }
        String now = OffsetDateTime.now().toString();
        if (po.getCreatedAt() == null) po.setCreatedAt(now);
        if (po.getUpdatedAt() == null) po.setUpdatedAt(now);
        if (po.getEnabled() == null) po.setEnabled(1);
        securityDao.insertCustomRule(po);
        rule.setId(po.getId());
        return toCustomEntity(po);
    }

    @Override
    public boolean updateCustomRule(SecurityCustomRuleEntity rule) {
        SecurityCustomRulePO po = toCustomPO(rule);
        po.setUpdatedAt(OffsetDateTime.now().toString());
        return securityDao.updateCustomRule(po) > 0;
    }

    @Override
    public boolean deleteCustomRule(String id) {
        return securityDao.deleteCustomRule(id) > 0;
    }

    // ==================== Findings ====================

    @Override
    public List<SecurityFindingEntity> getAllFindings(int offset, int limit) {
        return securityDao.getAllFindings(offset, limit).stream().map(this::toEntity).collect(Collectors.toList());
    }

    @Override
    public int countFindings() {
        return securityDao.countFindings();
    }

    // ==================== Conversion ====================

    private SecurityFindingPO toPO(SecurityFindingEntity entity) {
        SecurityFindingPO po = new SecurityFindingPO();
        po.setId(entity.getId() != null ? entity.getId() : UUID.randomUUID().toString());
        po.setLogId(entity.getLogId());
        po.setPhase(entity.getPhase());
        po.setCategory(entity.getCategory());
        po.setRuleId(entity.getRuleId());
        po.setSeverity(entity.getSeverity());
        po.setTitle(entity.getTitle());
        po.setDescription(entity.getDescription());
        po.setLocation(entity.getLocation());
        po.setEvidenceMasked(entity.getEvidenceMasked());
        po.setEvidenceHash(entity.getEvidenceHash());
        po.setAction(entity.getAction());
        po.setCreatedAt(entity.getCreatedAt() != null ? entity.getCreatedAt() : OffsetDateTime.now().toString());
        return po;
    }

    private SecurityFindingEntity toEntity(SecurityFindingPO po) {
        return SecurityFindingEntity.builder()
                .id(po.getId())
                .logId(po.getLogId())
                .phase(po.getPhase())
                .category(po.getCategory())
                .ruleId(po.getRuleId())
                .severity(po.getSeverity())
                .title(po.getTitle())
                .description(po.getDescription())
                .location(po.getLocation())
                .evidenceMasked(po.getEvidenceMasked())
                .evidenceHash(po.getEvidenceHash())
                .action(po.getAction())
                .createdAt(po.getCreatedAt())
                .build();
    }

    private SecurityBuiltinRuleEntity toBuiltinEntity(SecurityBuiltinRulePO po) {
        return SecurityBuiltinRuleEntity.builder()
                .id(po.getId())
                .category(po.getCategory())
                .ruleId(po.getRuleId())
                .name(po.getName())
                .description(po.getDescription())
                .severity(po.getSeverity())
                .pattern(po.getPattern())
                .action(po.getAction())
                .enabled(po.getEnabled())
                .createdAt(po.getCreatedAt())
                .updatedAt(po.getUpdatedAt())
                .build();
    }

    private SecurityCustomRuleEntity toCustomEntity(SecurityCustomRulePO po) {
        return SecurityCustomRuleEntity.builder()
                .id(po.getId())
                .category(po.getCategory())
                .name(po.getName())
                .description(po.getDescription())
                .severity(po.getSeverity())
                .pattern(po.getPattern())
                .action(po.getAction())
                .enabled(po.getEnabled())
                .createdAt(po.getCreatedAt())
                .updatedAt(po.getUpdatedAt())
                .build();
    }

    private SecurityCustomRulePO toCustomPO(SecurityCustomRuleEntity entity) {
        SecurityCustomRulePO po = new SecurityCustomRulePO();
        po.setId(entity.getId());
        po.setCategory(entity.getCategory());
        po.setName(entity.getName());
        po.setDescription(entity.getDescription());
        po.setSeverity(entity.getSeverity());
        po.setPattern(entity.getPattern());
        po.setAction(entity.getAction());
        po.setEnabled(entity.getEnabled());
        po.setCreatedAt(entity.getCreatedAt());
        po.setUpdatedAt(entity.getUpdatedAt());
        return po;
    }
}
