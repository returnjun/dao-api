package daoha.top.domain.stats.model.valobj;

/** 首页使用的请求摘要，按入库顺序展示。 */
public record RecentRequest(String model, String channelName, Integer statusCode,
                            Long durationMs, Long totalTokens, String createdAt) {
}
