package daoha.top.cases.prompt;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import daoha.top.api.IPromptTemplateService;
import daoha.top.api.dto.PromptTemplateDTO;
import daoha.top.domain.prompt.model.entity.PromptTemplateEntity;
import daoha.top.domain.prompt.service.PromptTemplateService;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Prompt 模板管理用例。
 * <p>
 * case 应用层：模板 CRUD 与渲染的管理面编排，委托 domain 层
 * {@link PromptTemplateService} 承担业务规则（重名校验、{{var}} 变量抽取与
 * 替换语义）；本类主要负责 DTO/实体转换与契约（IPromptTemplateService）落地。
 *
 * @author daohaha
 */
@Slf4j
@Service
public class PromptTemplateServiceCase implements IPromptTemplateService {

    private final PromptTemplateService templateService;

    public PromptTemplateServiceCase(PromptTemplateService templateService) {
        this.templateService = templateService;
    }

    /** 列出全部模板。 */
    @Override
    public List<PromptTemplateDTO> listTemplates() {
        return templateService.listAll().stream().map(this::toDTO).collect(Collectors.toList());
    }

    /** 按 id 查询模板；不存在时返回 null。 */
    @Override
    public PromptTemplateDTO getTemplate(String id) {
        return toDTO(templateService.getById(id));
    }

    /** 创建模板（name 全局唯一，变量清单由领域层抽取）；重名时领域层抛 IllegalArgumentException。 */
    @Override
    public PromptTemplateDTO createTemplate(PromptTemplateDTO dto) {
        PromptTemplateEntity created = templateService.create(toEntity(dto));
        return toDTO(created);
    }

    /** 全量更新模板。 */
    @Override
    public boolean updateTemplate(PromptTemplateDTO dto) {
        return templateService.update(toEntity(dto));
    }

    /** 删除模板。 */
    @Override
    public boolean deleteTemplate(String id) {
        return templateService.delete(id);
    }

    /** 按名称渲染：用 variables 实例化 {{var}}；模板不存在抛异常，缺失占位符保留原样。 */
    @Override
    public String render(String name, Map<String, String> variables) {
        return templateService.render(name, variables);
    }

    // ==================== Conversion ====================
    // DTO ↔ 领域实体 双向转换；null 入参返回 null，保持空语义透传

    private PromptTemplateDTO toDTO(PromptTemplateEntity entity) {
        if (entity == null) return null;
        return PromptTemplateDTO.builder()
                .id(entity.getId())
                .name(entity.getName())
                .description(entity.getDescription())
                .template(entity.getTemplate())
                .variables(entity.getVariables())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    private PromptTemplateEntity toEntity(PromptTemplateDTO dto) {
        if (dto == null) return null;
        return PromptTemplateEntity.builder()
                .id(dto.getId())
                .name(dto.getName())
                .description(dto.getDescription())
                .template(dto.getTemplate())
                .variables(dto.getVariables())
                .createdAt(dto.getCreatedAt())
                .updatedAt(dto.getUpdatedAt())
                .build();
    }
}
