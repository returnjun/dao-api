package daoha.top.domain.stats.adapter.repository;

import daoha.top.domain.log.model.entity.LogStatsEntity;

/**
 * @author daohaha
 */
public interface IStatsRepository {
    LogStatsEntity getDashboardStats();
}
