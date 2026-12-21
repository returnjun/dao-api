package daoha.top.infrastructure.dao;

import daoha.top.domain.security.model.valobj.AuditEvent;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface IAuditEventDao {
    int insert(AuditEvent event);

    List<AuditEvent> list(@Param("offset") long offset, @Param("limit") int limit);

    long count();
}
