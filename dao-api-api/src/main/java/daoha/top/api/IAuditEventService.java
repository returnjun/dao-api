package daoha.top.api;

import daoha.top.api.dto.AuditEventDTO;

import java.util.List;

public interface IAuditEventService {
    void append(AuditEventDTO event);

    List<AuditEventDTO> listEvents(int page, int size);

    long countEvents();

    /** 当前实例自启动以来未能落库的审计事件数量。 */
    long failedWrites();
}
