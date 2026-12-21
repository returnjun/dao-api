package daoha.top.trigger.http.admin;

import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;
import daoha.top.api.IChannelService;
import daoha.top.api.IModelSyncService;
import daoha.top.api.dto.*;
import daoha.top.api.response.Response;
import daoha.top.types.enums.ResponseCode;

import java.util.List;

/**
 * 渠道管理面 HTTP 入口（管理台 REST API）。
 * <p>
 * trigger 适配层：位于 /api/v1/channels 前缀下（免数据面鉴权，走管理面边界），
 * 职责是渠道 CRUD、启停、连通性测试、多 Key 池管理、健康探测与导入导出的
 * 请求-响应映射，业务规则全部下沉到 {@link IChannelService}（应用层用例编排）。
 * 统一返回 Response 包装结构（code=0000 表示成功）。
 * <p>
 * 多 Key 池语义：一个渠道可挂多个上游 Key（weight 决定加权采样概率、
 * status=1 启用），调度器按权重选 Key 实现负载分摊与故障隔离。
 *
 * @author daohaha
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/channels")
public class ChannelController {

    private final IChannelService channelService;
    private final IModelSyncService syncService;

    public ChannelController(IChannelService channelService, IModelSyncService syncService) {
        this.channelService = channelService;
        this.syncService = syncService;
    }

    @PostMapping(value = "/discover-models", consumes = "application/json")
    public Response<ModelDiscoveryDTO> discoverModels(@RequestBody ModelDiscoveryRequest request) {
        return Response.success(syncService.preview(request));
    }

    @PostMapping("/{id}/sync-models")
    public Response<ModelSyncResultDTO> syncModels(@PathVariable String id,
                    @RequestParam(defaultValue = "false") boolean replaceWildcard) {
        return Response.success(syncService.sync(id, replaceWildcard));
    }

    @GetMapping("/{id}/model-sync")
    public Response<ModelSyncResultDTO> modelSync(@PathVariable String id) {
        return Response.success(syncService.lastResult(id));
    }

    /** 列出全部渠道（含停用渠道，便于管理台展示完整列表）。 */
    @GetMapping
    public Response<List<ChannelDTO>> list() {
        return Response.<List<ChannelDTO>>builder()
                .code("0000").info("成功")
                .data(channelService.listChannels())
                .build();
    }

    /** 按 id 查询单个渠道详情；不存在时 data 为 null。 */
    @GetMapping("/{id}")
    public Response<ChannelDTO> get(@PathVariable String id) {
        return Response.<ChannelDTO>builder()
                .code("0000").info("成功")
                .data(channelService.getChannel(id))
                .build();
    }

    /** 创建渠道；未指定 id 时由应用层生成 UUID。 */
    @PostMapping
    public Response<ChannelDTO> create(@RequestBody ChannelDTO channel) {
        return Response.<ChannelDTO>builder()
                .code("0000").info("成功")
                .data(channelService.createChannel(channel))
                .build();
    }

    /** 更新渠道；路径 id 优先于 body 内的 id（防止 body 被篡改更新到其他渠道）。 */
    @PutMapping("/{id}")
    public Response<Boolean> update(@PathVariable String id, @RequestBody ChannelDTO channel) {
        channel.setId(id);
        return channelService.updateChannel(channel) ? Response.success(true)
                : Response.fail(ResponseCode.UN_ERROR, "渠道或模型列表已变更，请刷新后重新编辑");
    }

    /** 启停渠道（status=1 启用/0 停用）；停用后 /v1/models 聚合与路由计划立即排除该渠道。 */
    @PatchMapping("/{id}/status")
    public Response<Boolean> toggleStatus(@PathVariable String id, @RequestParam Integer status) {
        return Response.<Boolean>builder()
                .code("0000").info("成功")
                .data(channelService.toggleChannelStatus(id, status))
                .build();
    }

    /** 删除渠道（含其 Key 池关联，级联语义由仓储层保证）。 */
    @DeleteMapping("/{id}")
    public Response<Boolean> delete(@PathVariable String id) {
        return Response.<Boolean>builder()
                .code("0000").info("成功")
                .data(channelService.deleteChannel(id))
                .build();
    }

    /** 单渠道连通性测试：按渠道类型选择适配器实测上游，结果（含耗时）回写 last_test_at/last_test_ok。 */
    @PostMapping("/{id}/test")
    public Response<TestChannelResultDTO> test(@PathVariable String id) {
        return Response.<TestChannelResultDTO>builder()
                .code("0000").info("成功")
                .data(channelService.testChannel(id))
                .build();
    }

    // ==================== 渠道多 Key 池 ====================

    /** 列出渠道 Key 池内全部 Key（含停用，便于管理台编辑）。 */
    @GetMapping("/{id}/keys")
    public Response<List<ChannelApiKeyDTO>> listKeys(@PathVariable String id) {
        return Response.<List<ChannelApiKeyDTO>>builder()
                .code("0000").info("成功")
                .data(channelService.listChannelKeys(id))
                .build();
    }

    /** 向 Key 池新增 Key；路径 id 覆盖 body 的 channelId，weight/status 缺省由应用层补默认值。 */
    @PostMapping("/{id}/keys")
    public Response<ChannelApiKeyDTO> createKey(@PathVariable String id, @RequestBody ChannelApiKeyDTO dto) {
        dto.setChannelId(id);
        return Response.<ChannelApiKeyDTO>builder()
                .code("0000").info("成功")
                .data(channelService.createChannelKey(dto))
                .build();
    }

    /** 更新 Key 池内某个 Key（改权重/启停/换 Key 值），以 body 内 id 定位。 */
    @PutMapping("/keys")
    public Response<Boolean> updateKey(@RequestBody ChannelApiKeyDTO dto) {
        return Response.<Boolean>builder()
                .code("0000").info("成功")
                .data(channelService.updateChannelKey(dto))
                .build();
    }

    /** 从 Key 池移除单个 Key。 */
    @DeleteMapping("/keys/{keyId}")
    public Response<Boolean> deleteKey(@PathVariable String keyId) {
        return Response.<Boolean>builder()
                .code("0000").info("成功")
                .data(channelService.deleteChannelKey(keyId))
                .build();
    }

    // ==================== 健康探测 ====================

    /** 批量健康探测：对全部启用渠道逐一执行连通性测试并持久化结果，返回每个渠道的探测结果。 */
    @PostMapping("/probe/all")
    public Response<List<TestChannelResultDTO>> probeAll() {
        return Response.<List<TestChannelResultDTO>>builder()
                .code("0000").info("成功")
                .data(channelService.probeAllChannels())
                .build();
    }

    // ==================== 导入导出 ====================

    /**
     * 导出全部渠道配置（含 Key 池）。
     * 安全规则：导出的 apiKey 统一掩码（保留前缀与末 4 位），
     * 防止导出文件泄露真实凭证；导入侧按掩码识别并保留原值。
     */
    @GetMapping("/export")
    public Response<List<Object>> export() {
        return Response.<List<Object>>builder()
                .code("0000").info("成功")
                .data(channelService.exportChannels())
                .build();
    }

    /**
     * 导入渠道（按 id → name 匹配做 upsert：命中更新、未命中新建）。
     * 掩码 Key 不覆盖真实凭证；逐条跳过非法条目并汇总到 warnings，
     * 返回 imported/updated/skipped 计数供管理台展示。
     */
    @PostMapping("/import")
    public Response<ChannelImportResultDTO> importChannels(@RequestBody List<Object> channels) {
        return Response.<ChannelImportResultDTO>builder()
                .code("0000").info("成功")
                .data(channelService.importChannels(channels))
                .build();
    }
}
