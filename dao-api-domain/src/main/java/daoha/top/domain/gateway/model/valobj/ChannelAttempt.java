package daoha.top.domain.gateway.model.valobj;

/** One dispatch in request order. No credential, URL, message, arguments or raw error. */
public record ChannelAttempt(int sequence, String channelId, String channelName, String upstreamModel,
                             String protocol, boolean stream, int statusCode, String errorCode,
                             String parameter, String requestId, long durationMs, boolean retryable,
                             boolean switched, boolean outputStarted, String adjustments) {
    public ChannelAttempt followedByAnotherAttempt() {
        return new ChannelAttempt(sequence, channelId, channelName, upstreamModel, protocol, stream,
                statusCode, errorCode, parameter, requestId, durationMs, retryable, true, outputStarted, adjustments);
    }

    public ChannelAttempt withModel(String safeModel) {
        return new ChannelAttempt(sequence, channelId, channelName, safeModel, protocol, stream,
                statusCode, errorCode, parameter, requestId, durationMs, retryable, switched, outputStarted, adjustments);
    }
}
