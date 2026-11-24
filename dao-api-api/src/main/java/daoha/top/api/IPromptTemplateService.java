package daoha.top.api;

import daoha.top.api.dto.PromptTemplateDTO;

import java.util.List;
import java.util.Map;

/**
 * Prompt 模板管理接口
 *
 * @author daohaha
 */
public interface IPromptTemplateService {

    List<PromptTemplateDTO> listTemplates();

    PromptTemplateDTO getTemplate(String id);

    PromptTemplateDTO createTemplate(PromptTemplateDTO dto);

    boolean updateTemplate(PromptTemplateDTO dto);

    boolean deleteTemplate(String id);

    /** 按名称渲染模板（{{变量}} 替换） */
    String render(String name, Map<String, String> variables);
}
