package daoha.top.cases.channel;

import com.alibaba.fastjson.JSON;
import daoha.top.api.IModelSyncService;
import daoha.top.api.dto.ModelSyncResultDTO;
import daoha.top.api.dto.ModelDiscoveryDTO;
import daoha.top.api.dto.ModelDiscoveryRequest;
import daoha.top.domain.channel.adapter.port.IModelCatalogPort;
import daoha.top.domain.channel.adapter.repository.IChannelRepository;
import daoha.top.domain.channel.adapter.repository.IModelSyncRepository;
import daoha.top.domain.channel.model.entity.ChannelApiKeyEntity;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.channel.model.valobj.ModelCatalogException;
import daoha.top.domain.channel.model.valobj.ChannelTypeVO;
import daoha.top.domain.channel.model.valobj.ModelSyncState;
import daoha.top.domain.channel.service.catalog.ModelCatalogPolicy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
public class ModelSyncServiceCase implements IModelSyncService {
    private final IChannelRepository channels;
    private final IModelSyncRepository history;
    private final IModelCatalogPort catalog;
    private final TransactionTemplate transaction;
    private final Set<String> running = ConcurrentHashMap.newKeySet();

    public ModelSyncServiceCase(IChannelRepository channels, IModelSyncRepository history,
                                IModelCatalogPort catalog, TransactionTemplate transaction) {
        this.channels = channels;
        this.history = history;
        this.catalog = catalog;
        this.transaction = transaction;
    }

    @Override
    public ModelDiscoveryDTO preview(ModelDiscoveryRequest input) {
        var type = ChannelTypeVO.fromValue(input.type());
        if (type == ChannelTypeVO.CUSTOM && !"custom".equals(input.type())) {
            throw new IllegalArgumentException("请选择有效的渠道类型");
        }
        String url = input.baseUrl() == null ? "" : input.baseUrl().strip();
        if (url.isEmpty() || url.length() > 1024) throw new IllegalArgumentException("请填写有效的 Base URL");
        String key = input.apiKey() == null ? "" : input.apiKey().strip();
        if (type != ChannelTypeVO.OLLAMA && (key.isBlank() || key.contains("***") || key.length() > 8192
                || key.chars().anyMatch(Character::isISOControl))) {
            throw new IllegalArgumentException("请填写有效的上游 API Key");
        }
        var channel = ChannelEntity.builder().baseUrl(url).type(type).apiKey(key).build();
        try {
            var preview = catalog.preview(channel);
            channel.setBaseUrl(preview.baseUrl());
            return new ModelDiscoveryDTO(preview.baseUrl(), preview.models(),
                    ChannelModelCapabilities.describe(channel, preview.models()));
        } catch (ModelCatalogException e) {
            throw new IllegalArgumentException(e.getMessage());
        }
    }

    @Override
    public ModelSyncResultDTO lastResult(String id) {
        ModelSyncState state = history.syncState(id);
        return state == null ? null : result(state);
    }

    @Override
    public void syncEnabledChannels() {
        for (ChannelEntity channel : channels.getEnabledChannels()) {
            if (!automatic(channel) || wildcard(channel)) continue;
            ModelSyncResultDTO report = run(channel.getId(), true, false);
            if (!report.success()) {
                log.warn("Model catalog sync skipped or failed for channel {}: {}", channel.getId(), report.message());
            }
        }
    }

    private boolean automatic(ChannelEntity channel) {
        return channel.getConfig() == null || !Boolean.FALSE.equals(channel.getConfig().get("modelSyncEnabled"));
    }

    private boolean wildcard(ChannelEntity channel) {
        return channel.getModels() == null || channel.getModels().isEmpty();
    }

    @Override
    public ModelSyncResultDTO sync(String id, boolean replaceWildcard) {
        return run(id, false, replaceWildcard);
    }

    private ModelSyncResultDTO run(String id, boolean scheduled, boolean replaceWildcard) {
        if (!running.add(id)) return skipped("该渠道正在同步");
        try {
            ChannelEntity snapshot = channels.getChannel(id);
            if (snapshot == null || !Integer.valueOf(1).equals(snapshot.getStatus())) return skipped("渠道不存在或已停用");
            if (scheduled && !automatic(snapshot)) return skipped("自动同步已关闭");
            if (wildcard(snapshot) && !replaceWildcard) return skipped("通配渠道须确认后才能替换模型列表");

            ModelSyncState previous = history.syncState(id);
            List<ChannelApiKeyEntity> pool = channels.getEnabledChannelKeys(id);
            long started = System.currentTimeMillis();
            // 网络等待期间不占用数据库事务。池中任一凭据失败，整次检查都不能证明某个模型下架。
            List<List<String>> catalogs = new ArrayList<>();
            try {
                if (pool.isEmpty()) {
                    catalogs.add(catalog.discover(snapshot));
                } else {
                    for (ChannelApiKeyEntity key : pool) {
                        ChannelEntity effective = ChannelEntity.builder()
                                .type(snapshot.getType()).baseUrl(snapshot.getBaseUrl()).config(snapshot.getConfig())
                                .apiKey(key.getApiKey()).build();
                        catalogs.add(catalog.discover(effective));
                    }
                }
                return persist(snapshot, pool, previous, started, catalogs, null);
            } catch (ModelCatalogException e) {
                return persist(snapshot, pool, previous, started, List.of(), e.getMessage());
            }
        } catch (RuntimeException e) {
            log.warn("Model catalog sync failed for channel {} ({})", id, e.getClass().getSimpleName());
            return skipped("同步未完成，请检查数据库迁移和渠道配置");
        } finally {
            running.remove(id);
        }
    }

    private ModelSyncResultDTO persist(ChannelEntity snapshot, List<ChannelApiKeyEntity> pool,
                                       ModelSyncState previous, long started, List<List<String>> catalogs,
                                       String error) {
        String id = snapshot.getId();
        return transaction.execute(tx -> {
            ChannelEntity current = history.lockChannel(id);
            if (!sameSource(snapshot, current) || !Objects.equals(previous, history.syncState(id))
                    || !pool.equals(channels.getEnabledChannelKeys(id))) {
                return skipped("渠道已变更，请刷新后重新同步");
            }
            List<String> models = current.getModels() == null ? List.of() : current.getModels();
            ModelSyncState state = previous == null ? new ModelSyncState() : previous;
            state.setAttemptedAt(started);
            state.setAdded(0);
            state.setRemoved(0);
            state.setTotal(models.size());
            state.setSuccess(false);
            state.setMessage(error);
            List<String> replacement = null;

            if (error == null) {
                Set<String> successes = state.getMissingSince().isEmpty() ? Set.of()
                        : history.successfulUpstreamModels(id, state.getLastCompleteAt());
                try {
                    var plan = ModelCatalogPolicy.reconcile(models,
                            current.getModelMapping() == null ? Map.of() : current.getModelMapping(),
                            catalogs, state.getMissingSince(), successes, started, ModelCatalogPolicy.exclusions(current.getConfig()));
                    if (JSON.toJSONString(plan.models()).getBytes(StandardCharsets.UTF_8).length > 65535) {
                        state.setMessage("合并后的模型目录超过存储容量，已保留原列表");
                    } else {
                        state.setSuccess(true);
                        state.setMessage("同步成功");
                        state.setLastCompleteAt(started);
                        state.setAdded(plan.added());
                        state.setRemoved(plan.removed());
                        state.setTotal(plan.models().size());
                        state.setMissingSince(plan.missingSince());
                        if (!models.equals(plan.models())) replacement = plan.models();
                    }
                } catch (IllegalArgumentException | IllegalStateException invalidCatalog) {
                    state.setMessage("没有完整且可用的共同模型目录，已保留原列表");
                }
            }
            history.saveSync(id, state, replacement);
            return result(state);
        });
    }

    private boolean sameSource(ChannelEntity before, ChannelEntity after) {
        return after != null && Objects.equals(before.getStatus(), after.getStatus())
                && before.getType() == after.getType()
                && Objects.equals(before.getBaseUrl(), after.getBaseUrl())
                && Objects.equals(before.getApiKey(), after.getApiKey())
                && Objects.equals(before.getConfig(), after.getConfig())
                && Objects.equals(before.getModelMapping(), after.getModelMapping())
                && Objects.equals(before.getModels(), after.getModels());
    }

    private ModelSyncResultDTO skipped(String message) {
        return new ModelSyncResultDTO(false, message, 0, 0, 0, 0, null);
    }

    private ModelSyncResultDTO result(ModelSyncState state) {
        return new ModelSyncResultDTO(state.isSuccess(), state.getMessage(), state.getAdded(), state.getRemoved(),
                state.getMissingSince().size(), state.getTotal(), Instant.ofEpochMilli(state.getAttemptedAt()).toString());
    }
}
