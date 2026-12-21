package daoha.top.domain.security.model.valobj;

/** 独立于可清理的请求日志。只以 traceId 关联，删除业务实体不会删除审计事件。 */
public record AuditEvent(String createdAt, String actor, String action, String target,
                         String result, String traceId, String clientIp, String detail) {
}
