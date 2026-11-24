package daoha.top.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Prompt 模板 DTO
 *
 * @author daohaha
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PromptTemplateDTO {
    private String id;
    /** 全局唯一模板名，渲染时按名引用 */
    private String name;
    private String description;
    /** 模板正文，可包含 {{variable}} 占位符 */
    private String template;
    /** 占位符变量名列表（服务端自动提取或调用方声明） */
    private List<String> variables;
    private String createdAt;
    private String updatedAt;
}
