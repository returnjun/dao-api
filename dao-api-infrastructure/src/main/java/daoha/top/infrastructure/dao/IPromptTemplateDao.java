package daoha.top.infrastructure.dao;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import daoha.top.infrastructure.dao.po.PromptTemplatePO;

import java.util.List;

/**
 * Prompt 模板 DAO
 *
 * @author daohaha
 */
@Mapper
public interface IPromptTemplateDao {

    /**
     * 查询全部模板，按创建时间倒序，供管理端列表展示。
     */
    List<PromptTemplatePO> listAll();

    /**
     * 按主键查单个模板。
     */
    PromptTemplatePO getById(@Param("id") String id);

    /**
     * 按名称查模板（name 唯一），业务渲染侧通常以此定位模板。
     */
    PromptTemplatePO getByName(@Param("name") String name);

    /**
     * 新增模板，name 重复会因唯一键冲突失败。
     */
    int insert(PromptTemplatePO po);

    /**
     * 更新模板的描述/内容/变量列表（name 不可改，作为业务标识）。
     */
    int update(PromptTemplatePO po);

    /**
     * 按主键删除模板。
     */
    int delete(@Param("id") String id);
}
