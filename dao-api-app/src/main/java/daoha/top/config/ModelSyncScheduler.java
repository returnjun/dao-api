package daoha.top.config;

import daoha.top.api.IModelSyncService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 每天从各个上游拉取只读目录，不发起逐模型推理。可独立于渠道连通性探测关闭。 */
@Component
@ConditionalOnProperty(name = "daoapi.model-sync.enabled", havingValue = "true", matchIfMissing = true)
public class ModelSyncScheduler {
    private final IModelSyncService service;

    public ModelSyncScheduler(IModelSyncService service) {
        this.service = service;
    }

    @Scheduled(fixedDelayString = "${daoapi.model-sync.interval-ms:86400000}",
               initialDelayString = "${daoapi.model-sync.initial-delay-ms:30000}")
    public void sync() {
        service.syncEnabledChannels();
    }
}
