package daoha.top.infrastructure.adapter.repository;

import com.alibaba.fastjson.JSON;
import org.springframework.stereotype.Repository;
import daoha.top.domain.prompt.adapter.repository.IPromptTemplateRepository;
import daoha.top.domain.prompt.model.entity.PromptTemplateEntity;
import daoha.top.infrastructure.dao.IPromptTemplateDao;
import daoha.top.infrastructure.dao.po.PromptTemplatePO;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Prompt 模板仓储实现，实现领域端口 IPromptTemplateRepository。
 * <p>
 * 负责 prompt_templates 表的 CRUD 与 PO/实体转换；variables 字段
 * 以 JSON 数组字符串落库，模板正文中的 {{变量}} 占位符由领域服务渲染。
 *
 * @author daohaha
 */
@Repository
public class PromptTemplateRepository implements IPromptTemplateRepository {

    private final IPromptTemplateDao dao;

    public PromptTemplateRepository(IPromptTemplateDao dao) {
        this.dao = dao;
    }

    @Override
    public List<PromptTemplateEntity> listAll() {
        return dao.listAll().stream().map(this::toEntity).collect(Collectors.toList());
    }

    @Override
    public PromptTemplateEntity getById(String id) {
        PromptTemplatePO po = dao.getById(id);
        return po != null ? toEntity(po) : null;
    }

    @Override
    public PromptTemplateEntity getByName(String name) {
        PromptTemplatePO po = dao.getByName(name);
        return po != null ? toEntity(po) : null;
    }

    @Override
    public PromptTemplateEntity create(PromptTemplateEntity entity) {
        PromptTemplatePO po = toPO(entity);
        if (po.getId() == null || po.getId().isEmpty()) {
            // 32 位无连字符 UUID，与建表 id 长度（varchar(64)）及库内主键风格保持一致
            po.setId(UUID.randomUUID().toString().replace("-", ""));
        }
        dao.insert(po);
        entity.setId(po.getId());
        return entity;
    }

    @Override
    public boolean update(PromptTemplateEntity entity) {
        return dao.update(toPO(entity)) > 0;
    }

    @Override
    public boolean delete(String id) {
        return dao.delete(id) > 0;
    }

    private PromptTemplateEntity toEntity(PromptTemplatePO po) {
        return PromptTemplateEntity.builder()
                .id(po.getId())
                .name(po.getName())
                .description(po.getDescription())
                .template(po.getTemplate())
                .variables(po.getVariables() != null ? JSON.parseArray(po.getVariables(), String.class) : null)
                .createdAt(po.getCreatedAt())
                .updatedAt(po.getUpdatedAt())
                .build();
    }

    private PromptTemplatePO toPO(PromptTemplateEntity entity) {
        PromptTemplatePO po = new PromptTemplatePO();
        po.setId(entity.getId() != null ? entity.getId() : UUID.randomUUID().toString().replace("-", ""));
        po.setName(entity.getName());
        po.setDescription(entity.getDescription());
        po.setTemplate(entity.getTemplate());
        po.setVariables(entity.getVariables() != null ? JSON.toJSONString(entity.getVariables()) : null);
        po.setCreatedAt(entity.getCreatedAt());
        po.setUpdatedAt(entity.getUpdatedAt());
        return po;
    }
}
