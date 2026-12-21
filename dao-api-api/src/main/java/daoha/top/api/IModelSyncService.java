package daoha.top.api;

import daoha.top.api.dto.ModelSyncResultDTO;
import daoha.top.api.dto.ModelDiscoveryDTO;
import daoha.top.api.dto.ModelDiscoveryRequest;

public interface IModelSyncService {
    ModelDiscoveryDTO preview(ModelDiscoveryRequest request);
    ModelSyncResultDTO sync(String channelId, boolean replaceWildcard);
    ModelSyncResultDTO lastResult(String channelId);
    void syncEnabledChannels();
}
