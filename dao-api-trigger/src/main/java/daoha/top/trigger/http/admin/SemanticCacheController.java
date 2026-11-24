package daoha.top.trigger.http.admin;

import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;
import daoha.top.api.ISemanticCacheService;
import daoha.top.api.response.Response;

import java.util.List;
import java.util.Map;

/**
 * 语义缓存管理端点（管理台 REST API）。
 * <p>
 * trigger 适配层：为网关数据面的语义缓存（相同/语义相近请求直接返回缓存响应，
 * 省去上游调用与 Token 开销）提供管理台视角的查询、统计与清理入口，
 * 业务委托 {@link ISemanticCacheService}（应用层用例）。
 *
 * @author daohaha
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/semantic-cache")
public class SemanticCacheController {

    private final ISemanticCacheService cacheService;

    public SemanticCacheController(ISemanticCacheService cacheService) {
        this.cacheService = cacheService;
    }

    /** 最近缓存条目列表（默认 50 条）；条目为摘要视图，不返回完整响应体。 */
    @GetMapping
    public Response<List<Map<String, Object>>> list(@RequestParam(defaultValue = "50") int limit) {
        return Response.<List<Map<String, Object>>>builder()
                .code("0000").info("成功")
                .data(cacheService.listRecent(limit))
                .build();
    }

    /** 缓存运行统计（如条目数、命中率、开关状态），供管理台观测缓存收益。 */
    @GetMapping("/stats")
    public Response<Map<String, Object>> stats() {
        return Response.<Map<String, Object>>builder()
                .code("0000").info("成功")
                .data(cacheService.stats())
                .build();
    }

    /** 清空全部缓存条目（不可逆操作，用于模型/提示词变更后的失效处理）。 */
    @DeleteMapping
    public Response<Boolean> clear() {
        return Response.<Boolean>builder()
                .code("0000").info("成功")
                .data(cacheService.clear())
                .build();
    }
}
