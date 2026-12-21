package daoha.top.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import daoha.top.domain.gateway.adapter.repository.ISemanticCacheRepository;
import daoha.top.domain.gateway.model.valobj.SemanticCacheSettings;
import daoha.top.domain.gateway.service.cache.SemanticCacheService;
import daoha.top.domain.prompt.adapter.repository.IPromptTemplateRepository;
import daoha.top.domain.prompt.service.PromptTemplateService;

/**
 * 语义缓存与 Prompt 模板装配。
 * <p>
 * 语义缓存配置项：
 * <ul>
 *   <li>waliapi.semantic-cache.enabled=false（需要存储响应时显式开启）</li>
 *   <li>waliapi.semantic-cache.ttl-minutes=1440（默认 24h）</li>
 *   <li>waliapi.semantic-cache.max-entries=10000</li>
 * </ul>
 *
 * @author daohaha
 */
@Configuration
public class CacheConfig {

    /**
     * 语义缓存运行参数（开关/TTL/容量上限），由配置文件注入并组装为领域值对象。
     */
    @Bean
    public SemanticCacheSettings semanticCacheSettings(
            @Value("${waliapi.semantic-cache.enabled:false}") boolean enabled,
            @Value("${waliapi.semantic-cache.ttl-minutes:1440}") int ttlMinutes,
            @Value("${waliapi.semantic-cache.max-entries:10000}") int maxEntries) {
        return SemanticCacheSettings.builder()
                .enabled(enabled)
                .ttlMinutes(ttlMinutes)
                .maxEntries(maxEntries)
                .build();
    }

    /**
     * 装配语义缓存领域服务：以仓储访问 semantic_cache 表，按 settings 控制命中与淘汰。
     */
    @Bean
    public SemanticCacheService semanticCacheService(ISemanticCacheRepository repository, SemanticCacheSettings settings) {
        return new SemanticCacheService(repository, settings);
    }

    /**
     * 装配 Prompt 模板领域服务：负责模板的 {{变量}} 渲染与仓储读写。
     */
    @Bean
    public PromptTemplateService promptTemplateService(IPromptTemplateRepository repository) {
        return new PromptTemplateService(repository);
    }
}
