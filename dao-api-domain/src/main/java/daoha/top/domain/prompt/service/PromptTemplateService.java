package daoha.top.domain.prompt.service;

import daoha.top.domain.prompt.adapter.repository.IPromptTemplateRepository;
import daoha.top.domain.prompt.model.entity.PromptTemplateEntity;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Prompt 模板领域服务：CRUD + 变量填充渲染。
 *
 * @author daohaha
 */
public class PromptTemplateService {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Pattern VAR_PATTERN = Pattern.compile("\\{\\{\\s*([a-zA-Z0-9_.]+)\\s*}}");

    private final IPromptTemplateRepository repository;

    public PromptTemplateService(IPromptTemplateRepository repository) {
        this.repository = repository;
    }

    /** 全量模板列表（管理台） */
    public List<PromptTemplateEntity> listAll() {
        return repository.listAll();
    }

    public PromptTemplateEntity getById(String id) {
        return repository.getById(id);
    }

    /**
     * 创建模板：校验必填与名称唯一；调用方未显式声明 variables 时，
     * 自动从模板正文提取占位符，减轻手工维护变量清单的负担。
     *
     * @throws IllegalArgumentException 名称为空或与已有模板重名
     */
    public PromptTemplateEntity create(PromptTemplateEntity entity) {
        if (entity.getName() == null || entity.getName().isEmpty()) {
            throw new IllegalArgumentException("Template name is required");
        }
        if (repository.getByName(entity.getName()) != null) {
            throw new IllegalArgumentException("Template name already exists: " + entity.getName());
        }
        if (entity.getVariables() == null || entity.getVariables().isEmpty()) {
            entity.setVariables(extractVariables(entity.getTemplate()));
        }
        entity.setId(UUID.randomUUID().toString().replace("-", ""));
        entity.setCreatedAt(LocalDateTime.now().format(FMT));
        entity.setUpdatedAt(LocalDateTime.now().format(FMT));
        return repository.create(entity);
    }

    /**
     * 更新模板（要求已存在 id），并刷新更新时间。
     *
     * @throws IllegalArgumentException id 为空
     */
    public boolean update(PromptTemplateEntity entity) {
        if (entity.getId() == null || entity.getId().isEmpty()) {
            throw new IllegalArgumentException("Template id is required");
        }
        entity.setUpdatedAt(LocalDateTime.now().format(FMT));
        return repository.update(entity);
    }

    public boolean delete(String id) {
        return repository.delete(id);
    }

    /**
     * 按模板名渲染：用 variables 中提供的值替换 {{占位符}}。
     *
     * @throws IllegalArgumentException 模板名不存在
     */
    public String render(String templateName, Map<String, String> variables) {
        PromptTemplateEntity entity = repository.getByName(templateName);
        if (entity == null) {
            throw new IllegalArgumentException("Template not found: " + templateName);
        }
        return renderContent(entity.getTemplate(), variables);
    }

    /**
     * 直接对模板正文做占位符替换（不经过仓储），供外部对临时文本做渲染。
     * 未提供值的占位符保留原文，便于调用方识别缺失变量而非静默产出空串。
     */
    public String renderContent(String template, Map<String, String> variables) {
        if (template == null) return null;
        Matcher matcher = VAR_PATTERN.matcher(template);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            String var = matcher.group(1);
            String replacement = variables != null && variables.containsKey(var) ? variables.get(var) : matcher.group(0);
            matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    /** 从模板内容中提取全部占位符变量名 */
    public List<String> extractVariables(String template) {
        if (template == null) return List.of();
        Matcher matcher = VAR_PATTERN.matcher(template);
        List<String> vars = new java.util.ArrayList<>();
        while (matcher.find()) {
            String var = matcher.group(1);
            if (!vars.contains(var)) {
                vars.add(var);
            }
        }
        return vars;
    }
}
