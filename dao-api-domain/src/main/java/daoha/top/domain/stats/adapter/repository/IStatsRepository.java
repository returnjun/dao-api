package daoha.top.domain.stats.adapter.repository;

import daoha.top.domain.log.model.entity.LogStatsEntity;
import daoha.top.domain.stats.model.valobj.ModelTestSample;
import daoha.top.domain.stats.model.valobj.ChannelModelTestSample;
import java.util.List;

/**
 * @author daohaha
 */
public interface IStatsRepository {
    LogStatsEntity getDashboardStats();
    List<ModelTestSample> getLatestModelTests();
    List<ChannelModelTestSample> getLatestChannelTests();
}
