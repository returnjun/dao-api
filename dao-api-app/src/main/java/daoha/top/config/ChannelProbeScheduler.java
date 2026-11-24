package daoha.top.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import daoha.top.api.dto.TestChannelResultDTO;
import daoha.top.api.IChannelService;

import java.util.List;

/**
 * 渠道主动健康探测 —— 对齐 Rust 版 last_probe_* 主动探测能力。
 * <p>
 * 默认开启、每 5 分钟探测一次所有启用渠道并回写 last_test_at / last_test_ok；
 * 可通过配置项调整：
 * <ul>
 *   <li>waliapi.probe.enabled=false 关闭</li>
 *   <li>waliapi.probe.interval-ms=300000 调整间隔</li>
 * </ul>
 *
 * @author daohaha
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "waliapi.probe.enabled", havingValue = "true", matchIfMissing = true)
public class ChannelProbeScheduler {

    private final IChannelService channelService;

    public ChannelProbeScheduler(IChannelService channelService) {
        this.channelService = channelService;
    }

    /**
     * 定时探测入口：遍历所有启用渠道执行连通性测试并回写 last_test_at / last_test_ok。
     * 使用 fixedDelay（上次结束后再计时）而非 fixedRate，避免上游响应慢导致任务堆积；
     * 失败渠道仅告警不抛出，保证调度线程不被单次探测异常中断。
     */
    @Scheduled(fixedDelayString = "${waliapi.probe.interval-ms:300000}",
            initialDelayString = "${waliapi.probe.initial-delay-ms:60000}")
    public void probeAll() {
        try {
            List<TestChannelResultDTO> results = channelService.probeAllChannels();
            long failed = results.stream().filter(r -> !r.isSuccess()).count();
            if (failed > 0) {
                log.warn("Channel probe finished: {} channel(s) failed", failed);
            } else {
                log.debug("Channel probe finished: {} channel(s) all healthy", results.size());
            }
        } catch (Exception e) {
            log.error("Channel probe error", e);
        }
    }
}
