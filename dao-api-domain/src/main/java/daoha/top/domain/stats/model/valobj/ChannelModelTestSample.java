package daoha.top.domain.stats.model.valobj;

/** 按渠道与模型聚合的历史探测结果，不读取上游或业务正文。 */
public record ChannelModelTestSample(String channelId, String model, String upstreamModel, String protocol,
                                     String testedAt, Long durationMs, Integer statusCode, String traceId) {}
