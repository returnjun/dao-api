package daoha.top.domain.channel.service.dispatcher;

import daoha.top.domain.channel.adapter.repository.IChannelRepository;
import daoha.top.domain.channel.model.entity.ApiKeyEntity;
import daoha.top.domain.channel.model.entity.ApiKeyStatsEntity;
import daoha.top.domain.channel.model.entity.ChannelApiKeyEntity;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.channel.model.entity.ChannelStatsEntity;
import daoha.top.domain.channel.model.valobj.ChannelTypeVO;
import daoha.top.domain.channel.model.valobj.RoutePlanVO;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Dispatcher 路由计划单元测试。
 * <p>
 * 测试目标：验证 Dispatcher.planRoute 生成的路由计划满足调度语义——
 * 候选渠道按优先级降序排列、model_mapping 正确映射上游模型、支持
 * API Key 渠道白名单过滤、排除停用渠道、无候选时返回空计划、
 * Key 池按权重采样选 Key 且空池时回退渠道主 Key。
 * 不依赖真实仓储，使用手写 Stub 隔离外部状态。
 *
 * @author daohaha
 */
class DispatcherTest {

    /** 手写仓储桩：可配置渠道与 Key 池 */
    private static class StubChannelRepository implements IChannelRepository {
        List<ChannelEntity> channels = new ArrayList<>();
        Map<String, List<ChannelApiKeyEntity>> keyPools = new HashMap<>();

        @Override public List<ChannelEntity> getAllChannels() { return channels; }
        @Override public ChannelEntity getChannel(String id) { return null; }
        @Override public List<ChannelEntity> getEnabledChannels() {
            return channels.stream().filter(c -> c.getStatus() != null && c.getStatus() == 1).toList();
        }
        @Override public ChannelEntity createChannel(ChannelEntity channel) { return channel; }
        @Override public boolean updateChannel(ChannelEntity channel) { return true; }
        @Override public boolean deleteChannel(String id) { return true; }
        @Override public boolean updateTestResult(String id, boolean ok) { return true; }
        @Override public List<ApiKeyEntity> getAllApiKeys() { return List.of(); }
        @Override public ApiKeyEntity getApiKey(String id) { return null; }
        @Override public ApiKeyEntity getApiKeyByKey(String key) { return null; }
        @Override public ApiKeyEntity createApiKey(ApiKeyEntity apiKey) { return apiKey; }
        @Override public boolean updateApiKey(ApiKeyEntity apiKey) { return true; }
        @Override public boolean deleteApiKey(String id) { return true; }
        @Override public boolean incrementQuotaUsed(String id, long delta) { return true; }
        @Override public boolean toggleChannelStatus(String id, Integer status) { return true; }
        @Override public List<ChannelStatsEntity> getChannelStats() { return List.of(); }
        @Override public List<ApiKeyStatsEntity> getApiKeyStats() { return List.of(); }
        @Override public List<ChannelApiKeyEntity> listChannelKeys(String channelId) { return keyPools.getOrDefault(channelId, List.of()); }
        @Override public List<ChannelApiKeyEntity> getEnabledChannelKeys(String channelId) {
            return listChannelKeys(channelId).stream().filter(k -> k.getStatus() != null && k.getStatus() == 1).toList();
        }
        @Override public ChannelApiKeyEntity getChannelKey(String id) { return null; }
        @Override public ChannelApiKeyEntity createChannelKey(ChannelApiKeyEntity channelKey) { return channelKey; }
        @Override public boolean updateChannelKey(ChannelApiKeyEntity channelKey) { return true; }
        @Override public boolean deleteChannelKey(String id) { return true; }
    }

    private ChannelEntity channel(String id, String name, int priority, int weight, List<String> models) {
        return ChannelEntity.builder()
                .id(id).name(name)
                .type(ChannelTypeVO.OPENAI)
                .baseUrl("https://api.example.com")
                .apiKey("sk-upstream-" + id)
                .models(models)
                .status(1).priority(priority).weight(weight)
                .build();
    }

    /** 测试用例：候选渠道按优先级降序（10→5→1）排列。 */
    @Test
    void planRoute_ordersCandidatesByPriorityDescending() {
        StubChannelRepository repo = new StubChannelRepository();
        repo.channels.add(channel("a", "low", 1, 10, List.of("gpt-4o")));
        repo.channels.add(channel("b", "high", 10, 1, List.of("gpt-4o")));
        repo.channels.add(channel("c", "mid", 5, 1, List.of("gpt-4o")));
        Dispatcher dispatcher = new Dispatcher(repo);

        RoutePlanVO plan = dispatcher.planRoute("gpt-4o", null);

        assertEquals(3, plan.getAttempts().size());
        assertEquals("b", plan.getAttempts().get(0).getChannel().getId());
        assertEquals("c", plan.getAttempts().get(1).getChannel().getId());
        assertEquals("a", plan.getAttempts().get(2).getChannel().getId());
    }

    /** 测试用例：model_mapping 生效，计划中的上游模型为映射后的模型名。 */
    @Test
    void planRoute_resolvesModelMapping() {
        StubChannelRepository repo = new StubChannelRepository();
        ChannelEntity mapped = channel("a", "mapped", 1, 1, List.of("gpt-4o"));
        mapped.setModelMapping(Map.of("gpt-4o", "deepseek-chat"));
        repo.channels.add(mapped);
        Dispatcher dispatcher = new Dispatcher(repo);

        RoutePlanVO plan = dispatcher.planRoute("gpt-4o", null);
        assertEquals("deepseek-chat", plan.getAttempts().get(0).getUpstreamModel());
    }

    /** 测试用例：传入 API Key 渠道白名单时，仅白名单内渠道进入计划。 */
    @Test
    void planRoute_filtersByAllowedChannels() {
        StubChannelRepository repo = new StubChannelRepository();
        repo.channels.add(channel("a", "allowed", 5, 1, List.of("gpt-4o")));
        repo.channels.add(channel("b", "blocked", 10, 1, List.of("gpt-4o")));
        Dispatcher dispatcher = new Dispatcher(repo);

        RoutePlanVO plan = dispatcher.planRoute("gpt-4o", List.of("a"));

        assertEquals(1, plan.getAttempts().size());
        assertEquals("a", plan.getAttempts().get(0).getChannel().getId());
    }

    /** 测试用例：停用渠道（status=0）不参与路由，即使优先级最高。 */
    @Test
    void planRoute_skipsDisabledChannels() {
        StubChannelRepository repo = new StubChannelRepository();
        ChannelEntity disabled = channel("a", "disabled", 10, 1, List.of("gpt-4o"));
        disabled.setStatus(0);
        repo.channels.add(disabled);
        repo.channels.add(channel("b", "enabled", 1, 1, List.of("gpt-4o")));
        Dispatcher dispatcher = new Dispatcher(repo);

        RoutePlanVO plan = dispatcher.planRoute("gpt-4o", null);

        assertEquals(1, plan.getAttempts().size());
        assertEquals("b", plan.getAttempts().get(0).getChannel().getId());
    }

    /** 测试用例：无渠道承载请求模型时返回空计划（由上层转为 404 类语义）。 */
    @Test
    void planRoute_returnsEmptyPlanWhenNoCandidate() {
        StubChannelRepository repo = new StubChannelRepository();
        repo.channels.add(channel("a", "other-model", 1, 1, List.of("claude-3")));
        Dispatcher dispatcher = new Dispatcher(repo);

        RoutePlanVO plan = dispatcher.planRoute("gpt-4o", null);
        assertTrue(plan.isEmpty());
    }

    /** 测试用例：Key 池加权采样——高权重 Key 占主导、停用 Key 永不入选（随机性用 200 次采样验证）。 */
    @Test
    void planRoute_picksKeyFromPoolByWeight() {
        StubChannelRepository repo = new StubChannelRepository();
        repo.channels.add(channel("a", "pooled", 1, 1, List.of("gpt-4o")));
        repo.keyPools.put("a", List.of(
                ChannelApiKeyEntity.builder().id("k1").channelId("a").apiKey("sk-pool-1").weight(1).status(1).build(),
                ChannelApiKeyEntity.builder().id("k2").channelId("a").apiKey("sk-pool-2").weight(9).status(1).build(),
                ChannelApiKeyEntity.builder().id("k3").channelId("a").apiKey("sk-pool-3").weight(5).status(0).build()
        ));
        Dispatcher dispatcher = new Dispatcher(repo);

        // 统计 200 次采样，高权重 Key 必须被采到；停用 Key 不应被采到
        int heavyCount = 0;
        for (int i = 0; i < 200; i++) {
            RoutePlanVO plan = dispatcher.planRoute("gpt-4o", null);
            String key = plan.getAttempts().get(0).getUpstreamApiKey();
            assertNotNull(key);
            assertNotEquals("sk-pool-3", key);
            if (key.equals("sk-pool-2")) heavyCount++;
        }
        assertTrue(heavyCount > 100, "weight-9 key should dominate samples, got " + heavyCount);
    }

    /** 测试用例：Key 池为空/不存在时回退为渠道主 Key（upstreamApiKey 为 null，由适配器取 channel.apiKey）。 */
    @Test
    void planRoute_fallsBackToPrimaryKeyWhenPoolEmpty() {
        StubChannelRepository repo = new StubChannelRepository();
        repo.channels.add(channel("a", "no-pool", 1, 1, List.of("gpt-4o")));
        Dispatcher dispatcher = new Dispatcher(repo);

        RoutePlanVO plan = dispatcher.planRoute("gpt-4o", null);
        assertNull(plan.getAttempts().get(0).getUpstreamApiKey());
    }
}
