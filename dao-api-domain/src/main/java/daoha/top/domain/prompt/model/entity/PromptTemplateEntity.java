package daoha.top.domain.prompt.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Prompt 模板实体 —— 支持形如 {{variable}} 的占位符
 *
 * @author daohaha
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PromptTemplateEntity {
    private String id;
    /** 全局唯一，创建时校验重复，供 render 按名取模板 */
    private String name;
    private String description;
    /** 模板正文，可包含 {{variable}} 占位符 */
    private String template;
    /** 占位符变量名列表；创建时未提供则自动从 template 提取 */
    private java.util.List<String> variables;
    private String createdAt;
    private String updatedAt;
}
