package daoha.top.domain.prompt.adapter.repository;

import daoha.top.domain.prompt.model.entity.PromptTemplateEntity;

import java.util.List;

/**
 * Prompt 模板仓储端口
 *
 * @author daohaha
 */
public interface IPromptTemplateRepository {

    List<PromptTemplateEntity> listAll();

    PromptTemplateEntity getById(String id);

    /** 按名称查询，渲染入口（render）依赖它定位模板 */
    PromptTemplateEntity getByName(String name);

    PromptTemplateEntity create(PromptTemplateEntity entity);

    boolean update(PromptTemplateEntity entity);

    boolean delete(String id);
}
