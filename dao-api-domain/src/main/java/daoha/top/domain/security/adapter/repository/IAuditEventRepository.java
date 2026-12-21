package daoha.top.domain.security.adapter.repository;

import daoha.top.domain.security.model.valobj.AuditEvent;

import java.util.List;

public interface IAuditEventRepository {
    void append(AuditEvent event);

    List<AuditEvent> list(long offset, int limit);

    long count();
}
