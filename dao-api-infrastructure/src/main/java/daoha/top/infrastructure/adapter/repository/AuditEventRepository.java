package daoha.top.infrastructure.adapter.repository;

import daoha.top.domain.security.adapter.repository.IAuditEventRepository;
import daoha.top.domain.security.model.valobj.AuditEvent;
import daoha.top.infrastructure.dao.IAuditEventDao;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Repository
public class AuditEventRepository implements IAuditEventRepository {
    private final IAuditEventDao dao;

    public AuditEventRepository(IAuditEventDao dao) {
        this.dao = dao;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void append(AuditEvent event) {
        if (dao.insert(event) != 1) throw new IllegalStateException("审计事件未写入");
    }

    @Override
    public List<AuditEvent> list(long offset, int limit) {
        return dao.list(offset, limit);
    }

    @Override
    public long count() {
        return dao.count();
    }
}
