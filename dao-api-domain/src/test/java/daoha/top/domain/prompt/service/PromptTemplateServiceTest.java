package daoha.top.domain.prompt.service;

import org.junit.jupiter.api.Test;
import daoha.top.domain.prompt.adapter.repository.IPromptTemplateRepository;
import daoha.top.domain.prompt.model.entity.PromptTemplateEntity;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * PromptTemplateService 单元测试。
 * <p>
 * 测试目标：验证模板领域服务的核心规则——创建时自动抽取 {{var}} 变量清单、
 * 渲染时替换全部已提供变量、缺失占位符保留原样、模板名唯一性约束、
 * 渲染不存在的模板报错。使用内存仓储桩隔离持久层。
 *
 * @author daohaha
 */
class PromptTemplateServiceTest {

    /** 内存仓储桩 */
    private static class InMemoryRepo implements IPromptTemplateRepository {
        final Map<String, PromptTemplateEntity> store = new HashMap<>();

        @Override public List<PromptTemplateEntity> listAll() { return List.copyOf(store.values()); }
        @Override public PromptTemplateEntity getById(String id) { return store.get(id); }
        @Override public PromptTemplateEntity getByName(String name) {
            return store.values().stream().filter(e -> name.equals(e.getName())).findFirst().orElse(null);
        }
        @Override public PromptTemplateEntity create(PromptTemplateEntity entity) {
            store.put(entity.getId(), entity);
            return entity;
        }
        @Override public boolean update(PromptTemplateEntity entity) {
            return store.replace(entity.getId(), entity) != null;
        }
        @Override public boolean delete(String id) { return store.remove(id) != null; }
    }

    /** 测试用例：创建模板时按出现顺序自动抽取 {{var}} 变量清单。 */
    @Test
    void create_extractsVariablesFromTemplate() {
        InMemoryRepo repo = new InMemoryRepo();
        PromptTemplateService service = new PromptTemplateService(repo);

        PromptTemplateEntity created = service.create(PromptTemplateEntity.builder()
                .name("greet")
                .template("Hello {{name}}, welcome to {{place}}!")
                .build());

        assertEquals(List.of("name", "place"), created.getVariables());
    }

    /** 测试用例：渲染时全部已提供变量被替换为实际值。 */
    @Test
    void render_replacesAllVariables() {
        InMemoryRepo repo = new InMemoryRepo();
        PromptTemplateService service = new PromptTemplateService(repo);
        service.create(PromptTemplateEntity.builder()
                .name("greet")
                .template("Hello {{name}}, welcome to {{place}}!")
                .variables(List.of("name", "place"))
                .build());

        String rendered = service.render("greet", Map.of("name", "Alice", "place", "Beijing"));

        assertEquals("Hello Alice, welcome to Beijing!", rendered);
    }

    /** 测试用例：未提供变量的占位符保留原样（宽松渲染，不因缺变量失败）。 */
    @Test
    void render_keepsMissingVariablePlaceholder() {
        PromptTemplateService service = new PromptTemplateService(new InMemoryRepo());

        String rendered = service.renderContent("Hi {{a}} and {{b}}", Map.of("a", "X"));

        assertEquals("Hi X and {{b}}", rendered);
    }

    /** 测试用例：模板名重复创建抛 IllegalArgumentException（唯一性约束）。 */
    @Test
    void create_rejectsDuplicateName() {
        PromptTemplateService service = new PromptTemplateService(new InMemoryRepo());
        service.create(PromptTemplateEntity.builder().name("dup").template("t").build());

        assertThrows(IllegalArgumentException.class,
                () -> service.create(PromptTemplateEntity.builder().name("dup").template("t2").build()));
    }

    /** 测试用例：渲染不存在的模板名抛 IllegalArgumentException。 */
    @Test
    void render_throwsWhenTemplateNotFound() {
        PromptTemplateService service = new PromptTemplateService(new InMemoryRepo());
        assertThrows(IllegalArgumentException.class, () -> service.render("nope", Map.of()));
    }
}
