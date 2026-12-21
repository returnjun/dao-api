package daoha.top.cases.security;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import daoha.top.api.ISecurityService;
import daoha.top.api.dto.SecurityBuiltinRuleDTO;
import daoha.top.api.dto.SecurityCustomRuleDTO;
import daoha.top.api.dto.SecurityFindingDTO;
import daoha.top.domain.security.adapter.repository.ISecurityRepository;
import daoha.top.domain.security.model.entity.SecurityBuiltinRuleEntity;
import daoha.top.domain.security.model.entity.SecurityCustomRuleEntity;
import daoha.top.domain.security.model.entity.SecurityFindingEntity;

import daoha.top.api.IAuditEventService;
import daoha.top.api.dto.SecuritySettingsDTO;
import daoha.top.domain.security.service.SecurityRuleValidator;
import java.util.Map;
import java.util.List;
import java.util.stream.Collectors;

/**
 * @author daohaha
 */
@Slf4j
@Service
public class SecurityServiceCase implements ISecurityService {

    private final ISecurityRepository securityRepository;

    private final SecurityPolicyService policy;
    private final IAuditEventService events;
    private final RequestJournal journal;

    public SecurityServiceCase(ISecurityRepository securityRepository, SecurityPolicyService policy,
                               IAuditEventService events, RequestJournal journal) {
        this.securityRepository = securityRepository;
        this.policy = policy;
        this.events = events;
        this.journal = journal;
    }

    @Override
    public SecuritySettingsDTO settings() { return policy.settings(); }

    @Override
    public SecuritySettingsDTO saveSettings(SecuritySettingsDTO value) { return policy.save(value); }

    @Override
    public Map<String, Long> summary() {
        var result = new java.util.LinkedHashMap<>(securityRepository.findingSummary());
        result.put("events", events.countEvents());
        result.put("failedWrites", events.failedWrites() + journal.failedWrites());
        return result;
    }

    private boolean changed(boolean success) {
        if (!success) throw new IllegalArgumentException("未找到该规则，请刷新");
        policy.invalidate();
        return true;
    }

    @Override
    public List<SecurityBuiltinRuleDTO> listBuiltinRules() {
        return securityRepository.getAllBuiltinRules().stream()
                .map(this::toBuiltinDTO)
                .collect(Collectors.toList());
    }

    @Override
    public boolean updateBuiltinRule(String id, Integer enabled, String severity) {
        SecurityRuleValidator.validateBuiltin(enabled, severity);
        return changed(securityRepository.updateBuiltinRule(id, enabled, severity));
    }

    @Override
    public List<SecurityCustomRuleDTO> listCustomRules() {
        return securityRepository.getAllCustomRules().stream()
                .map(this::toCustomDTO)
                .collect(Collectors.toList());
    }

    @Override
    public SecurityCustomRuleDTO createCustomRule(SecurityCustomRuleDTO rule) {
        SecurityCustomRuleEntity entity = toCustomEntity(rule);
        if (entity.getEnabled() == null) entity.setEnabled(1);
        SecurityRuleValidator.validateCustom(entity);
        SecurityCustomRuleEntity created = securityRepository.createCustomRule(entity);
        policy.invalidate();
        return toCustomDTO(created);
    }

    @Override
    public boolean updateCustomRule(String id, SecurityCustomRuleDTO rule) {
        SecurityCustomRuleEntity entity = securityRepository.getAllCustomRules().stream()
                .filter(r -> id.equals(r.getId())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("未找到该规则，请刷新"));
        if (rule.getEnabled() != null) entity.setEnabled(rule.getEnabled());
        if (rule.getCategory() != null) entity.setCategory(rule.getCategory());
        if (rule.getName() != null) entity.setName(rule.getName());
        if (rule.getPattern() != null) entity.setPattern(rule.getPattern());
        if (rule.getSeverity() != null) entity.setSeverity(rule.getSeverity());
        if (rule.getAction() != null) entity.setAction(rule.getAction());
        if (rule.getDescription() != null) entity.setDescription(rule.getDescription());
        SecurityRuleValidator.validateCustom(entity);
        return changed(securityRepository.updateCustomRule(entity));
    }

    @Override
    public boolean deleteCustomRule(String id) {
        return changed(securityRepository.deleteCustomRule(id));
    }

    @Override
    public List<SecurityFindingDTO> listFindings(int page, int size) {
        if (page < 1 || page > 1000000 || size < 1 || size > 100) throw new IllegalArgumentException("页码或每页数量超出范围");
        int offset = (page - 1) * size;
        return securityRepository.getAllFindings(offset, size).stream()
                .map(this::toFindingDTO)
                .collect(Collectors.toList());
    }

    @Override
    public int countFindings() {
        return securityRepository.countFindings();
    }

    @Override
    public List<SecurityFindingDTO> getFindingsByLogId(String logId) {
        return securityRepository.getFindingsByLogId(logId).stream()
                .map(this::toFindingDTO)
                .collect(Collectors.toList());
    }

    // ==================== Conversion ====================

    private SecurityBuiltinRuleDTO toBuiltinDTO(SecurityBuiltinRuleEntity entity) {
        return SecurityBuiltinRuleDTO.builder()
                .id(entity.getId())
                .category(entity.getCategory())
                .ruleId(entity.getRuleId())
                .name(entity.getName())
                .description(entity.getDescription())
                .severity(entity.getSeverity())
                .pattern(entity.getPattern())
                .action(entity.getAction())
                .enabled(entity.getEnabled())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    private SecurityCustomRuleDTO toCustomDTO(SecurityCustomRuleEntity entity) {
        return SecurityCustomRuleDTO.builder()
                .id(entity.getId())
                .category(entity.getCategory())
                .name(entity.getName())
                .description(entity.getDescription())
                .severity(entity.getSeverity())
                .pattern(entity.getPattern())
                .action(entity.getAction())
                .enabled(entity.getEnabled())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    private SecurityCustomRuleEntity toCustomEntity(SecurityCustomRuleDTO dto) {
        return SecurityCustomRuleEntity.builder()
                .category(dto.getCategory())
                .name(dto.getName())
                .description(dto.getDescription())
                .severity(dto.getSeverity())
                .pattern(dto.getPattern())
                .action(dto.getAction())
                .enabled(dto.getEnabled())
                .build();
    }

    private SecurityFindingDTO toFindingDTO(SecurityFindingEntity entity) {
        return SecurityFindingDTO.builder()
                .id(entity.getId())
                .logId(entity.getLogId())
                .phase(entity.getPhase())
                .category(entity.getCategory())
                .ruleId(entity.getRuleId())
                .severity(entity.getSeverity())
                .title(entity.getTitle())
                .description(entity.getDescription())
                .location(entity.getLocation())
                .evidenceMasked(entity.getEvidenceMasked())
                .evidenceHash(entity.getEvidenceHash())
                .action(entity.getAction())
                .createdAt(entity.getCreatedAt())
                .build();
    }
}
