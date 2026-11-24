package daoha.top.infrastructure.dao.po;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Prompt 模板 PO，对应表 prompt_templates。
 * <p>
 * 可复用的系统/用户 Prompt 模板，模板内容支持 {{变量}} 占位符，
 * 渲染时按 variables 声明的变量列表做替换。
 * <p>
 * 字段含义：
 * <ul>
 *   <li>id —— 主键（32 位无连字符 UUID，与库内其他表风格一致）</li>
 *   <li>name —— 模板名称，表内唯一，作为业务侧查找键</li>
 *   <li>description —— 模板用途描述</li>
 *   <li>template —— 模板正文，含 {{变量}} 占位符</li>
 *   <li>variables —— 变量名列表（JSON 数组字符串），用于前端表单与渲染校验</li>
 *   <li>createdAt / updatedAt —— 创建/更新时间</li>
 * </ul>
 *
 * @author daohaha
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PromptTemplatePO {
    private String id;
    private String name;
    private String description;
    private String template;
    private String variables;
    private String createdAt;
    private String updatedAt;
}
