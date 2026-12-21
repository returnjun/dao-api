package daoha.top.cases.security;

import daoha.top.api.IAuditEventService;
import daoha.top.api.dto.AuditEventDTO;
import daoha.top.domain.security.adapter.repository.IAuditEventRepository;
import daoha.top.domain.security.model.valobj.AuditEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

@Slf4j
@Service
public class AuditEventServiceCase implements IAuditEventService {
    private final IAuditEventRepository repository;
    private final AtomicLong failedWrites = new AtomicLong();

    public AuditEventServiceCase(IAuditEventRepository repository) {
        this.repository = repository;
    }

    @Override
    public void append(AuditEventDTO event) {
        try {
            repository.append(new AuditEvent(null, event.actor(), event.action(), event.target(), event.result(),
                    event.traceId(), event.clientIp(), event.detail()));
        } catch (RuntimeException e) {
            // 审计故障不能改写已完成的操作或改变鉴权结论。数据库异常文本可能包含参数。
            log.error("审计写入失败，累计 {} 次，异常类型 {}", failedWrites.incrementAndGet(), e.getClass().getSimpleName());
        }
    }

    @Override
    public List<AuditEventDTO> listEvents(int page, int size) {
        if (page < 1 || size < 1 || size > 100) {
            throw new IllegalArgumentException("页码须为正数，每页事件数须为 1 至 100");
        }
        return repository.list((page - 1L) * size, size).stream()
                .map(e -> new AuditEventDTO(e.createdAt(), e.actor(), e.action(), e.target(), e.result(),
                        e.traceId(), e.clientIp(), e.detail()))
                .toList();
    }

    @Override
    public long countEvents() {
        return repository.count();
    }

    @Override
    public long failedWrites() {
        return failedWrites.get();
    }
}
