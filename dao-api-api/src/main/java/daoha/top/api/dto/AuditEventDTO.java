package daoha.top.api.dto;

/** 安全审计事件。时间由数据库写入，禁止传入原始报文、凭证或异常消息。 */
public record AuditEventDTO(String createdAt, String actor, String action, String target,
                            String result, String traceId, String clientIp, String detail) {
}
