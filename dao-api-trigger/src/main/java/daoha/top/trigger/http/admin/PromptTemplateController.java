package daoha.top.trigger.http.admin;

import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;
import daoha.top.api.IPromptTemplateService;
import daoha.top.api.dto.PromptTemplateDTO;
import daoha.top.api.response.Response;

import java.util.List;
import java.util.Map;

/**
 * Prompt 模板管理端点（管理台 REST API）。
 * <p>
 * trigger 适配层：提供模板 CRUD 与按名渲染两个能力。模板使用 {{var}} 占位符，
 * 创建时自动抽取变量清单；render 端点用传入变量实例化模板得到最终 Prompt，
 * 业务规则（重名校验、变量替换）委托 {@link IPromptTemplateService}（应用层用例）。
 *
 * @author daohaha
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/prompt-templates")
public class PromptTemplateController {

    private final IPromptTemplateService templateService;

    public PromptTemplateController(IPromptTemplateService templateService) {
        this.templateService = templateService;
    }

    /** 列出全部模板。 */
    @GetMapping
    public Response<List<PromptTemplateDTO>> list() {
        return Response.<List<PromptTemplateDTO>>builder()
                .code("0000").info("成功")
                .data(templateService.listTemplates())
                .build();
    }

    /** 按 id 查询模板；不存在时 data 为 null。 */
    @GetMapping("/{id}")
    public Response<PromptTemplateDTO> get(@PathVariable String id) {
        return Response.<PromptTemplateDTO>builder()
                .code("0000").info("成功")
                .data(templateService.getTemplate(id))
                .build();
    }

    /** 创建模板；name 全局唯一，变量清单从 template 中的 {{var}} 自动抽取。 */
    @PostMapping
    public Response<PromptTemplateDTO> create(@RequestBody PromptTemplateDTO dto) {
        return Response.<PromptTemplateDTO>builder()
                .code("0000").info("成功")
                .data(templateService.createTemplate(dto))
                .build();
    }

    /** 更新模板；路径 id 优先于 body 内 id。 */
    @PutMapping("/{id}")
    public Response<Boolean> update(@PathVariable String id, @RequestBody PromptTemplateDTO dto) {
        dto.setId(id);
        return Response.<Boolean>builder()
                .code("0000").info("成功")
                .data(templateService.updateTemplate(dto))
                .build();
    }

    /** 删除模板。 */
    @DeleteMapping("/{id}")
    public Response<Boolean> delete(@PathVariable String id) {
        return Response.<Boolean>builder()
                .code("0000").info("成功")
                .data(templateService.deleteTemplate(id))
                .build();
    }

    /**
     * 按名称渲染模板：用 variables 替换 {{var}} 占位符并返回最终文本。
     * body 可缺省（无变量模板）；模板不存在或变量缺失的报错语义由应用层定义
     * （缺失占位符保留原样）。
     */
    @PostMapping("/{name}/render")
    public Response<String> render(@PathVariable String name, @RequestBody(required = false) Map<String, String> variables) {
        return Response.<String>builder()
                .code("0000").info("成功")
                .data(templateService.render(name, variables))
                .build();
    }
}
