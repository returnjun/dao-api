package daoha.top.cases.security;

import daoha.top.domain.log.adapter.repository.ILogRepository;
import daoha.top.domain.log.model.entity.RequestLogEntity;
import daoha.top.domain.security.adapter.repository.ISecurityRepository;
import daoha.top.domain.security.model.entity.SecurityFindingEntity;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.concurrent.atomic.LongAdder;

/** 请求元数据与明细原子落库。写入失败单独计数，异常本身可能包含 SQL 参数，禁止输出。 */
@Service
@Slf4j
@RequiredArgsConstructor
public class RequestJournal {
    private final ILogRepository logs;
    private final ISecurityRepository security;
    private final TransactionTemplate transaction;
    private final LongAdder failures = new LongAdder();

    public void record(RequestLogEntity entry, List<SecurityFindingEntity> findings) {
        try {
            transaction.executeWithoutResult(status -> {
                logs.insertLog(entry);
                findings.forEach(f -> f.setLogId(entry.getId()));
                security.saveFindings(findings);
            });
        } catch (RuntimeException error) {
            failures.increment();
            log.error("Request audit failed trace={} type={}", entry.getTraceId(), error.getClass().getSimpleName());
        }
    }

    long failedWrites() { return failures.sum(); }
}
