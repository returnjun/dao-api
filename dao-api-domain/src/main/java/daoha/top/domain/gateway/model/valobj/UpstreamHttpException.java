package daoha.top.domain.gateway.model.valobj;

/** 上游明确拒绝请求或发送失败事件。异常中仅保留可公开的诊断字段。 */
public class UpstreamHttpException extends RuntimeException {
    private final int status;
    private final String errorCode;
    private final String parameter;
    private final String requestId;

    /** 兼容旧调用。原始错误正文可能含凭据或提示词，禁止拼入异常。 */
    public UpstreamHttpException(int status, String ignoredBody) {
        this(status, "upstream_http_error", null, null);
    }

    public UpstreamHttpException(int status, String errorCode, String parameter, String requestId) {
        super("Upstream HTTP " + status);
        this.status = status;
        this.errorCode = errorCode;
        this.parameter = parameter;
        this.requestId = requestId;
    }

    public int status() {
        return status;
    }

    public String errorCode() { return errorCode; }

    public String parameter() { return parameter; }

    public String requestId() { return requestId; }

    public boolean rejectedRequest() {
        return status >= 400 && status < 500;
    }
}
