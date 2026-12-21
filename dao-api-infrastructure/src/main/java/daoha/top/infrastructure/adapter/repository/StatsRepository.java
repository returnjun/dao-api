package daoha.top.infrastructure.adapter.repository;

import daoha.top.domain.log.model.entity.LogStatsEntity;
import daoha.top.domain.stats.adapter.repository.IStatsRepository;
import daoha.top.domain.stats.model.valobj.ModelTestSample;
import daoha.top.domain.stats.model.valobj.ChannelModelTestSample;
import java.util.List;
import daoha.top.infrastructure.dao.ILogDao;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class StatsRepository implements IStatsRepository {
    private static final int ACTIVITY_LIMIT = 50;
    private final ILogDao logDao;

    public StatsRepository(ILogDao logDao) {
        this.logDao = logDao;
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public LogStatsEntity getDashboardStats() {
        LogStatsEntity snapshot = logDao.getDashboardStats();
        snapshot.setRecentRequests(logDao.getRecentActivity(ACTIVITY_LIMIT));
        return snapshot;
    }

    @Override
    public List<ModelTestSample> getLatestModelTests() {
        return logDao.getLatestModelTests();
    }

    @Override
    public List<ChannelModelTestSample> getLatestChannelTests() {
        return logDao.getLatestChannelTests(logDao.hasAttemptTable());
    }
}
