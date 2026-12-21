package daoha.top.domain.channel.adapter.repository;

import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.channel.model.valobj.ModelSyncState;

import java.util.List;
import java.util.Set;

public interface IModelSyncRepository {
    ChannelEntity lockChannel(String channelId);
    ModelSyncState syncState(String channelId);
    Set<String> successfulUpstreamModels(String channelId, long since);
    /** models 为 null 时只记录检查结果。 */
    void saveSync(String channelId, ModelSyncState state, List<String> models);
}
