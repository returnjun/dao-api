package daoha.top.domain.gateway.service.route;

import daoha.top.domain.channel.adapter.port.IChannelAdaptor;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.channel.model.valobj.DispatchResultVO;
import daoha.top.domain.channel.model.valobj.RoutePlanVO;
import daoha.top.domain.gateway.model.entity.ProxyRequestEntity;
import daoha.top.domain.gateway.model.entity.ProxyResponseEntity;
import daoha.top.domain.gateway.model.valobj.ChannelAttempt;
import daoha.top.domain.gateway.model.valobj.UpstreamHttpException;
import daoha.top.domain.gateway.service.billing.BillingException;
import daoha.top.domain.gateway.service.billing.BillingService;
import daoha.top.domain.protocol.service.protocol.AnthropicStreamConverter;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Both delivery modes share the same route policy, per-attempt billing and diagnostics. */
@Slf4j
public class PlanExecutor {
    private final Map<String, IChannelAdaptor> adaptorMap;
    private final BillingService billing;

    public PlanExecutor(Map<String, IChannelAdaptor> adaptorMap) {
        this(adaptorMap, null);
    }

    public PlanExecutor(Map<String, IChannelAdaptor> adaptorMap, BillingService billing) {
        this.adaptorMap = adaptorMap;
        this.billing = billing;
    }

    /** Only transient failures before any output can move to a different channel. */
    static boolean retryable(int status, boolean outputStarted) {
        return !outputStarted && (status == 0 || status == 408 || status == 429 || status >= 500 && status < 600);
    }

    public ProxyResponseEntity execute(ProxyRequestEntity request, RoutePlanVO plan) {
        return dispatch(request, plan, null, null);
    }

    public void executeStream(ProxyRequestEntity request, RoutePlanVO plan, Consumer<String> onChunk,
                              Consumer<Throwable> onError, Runnable onComplete) {
        executeStream(request, plan, null, onChunk, onError, onComplete);
    }

    public void executeStream(ProxyRequestEntity request, RoutePlanVO plan,
                              Consumer<ProxyResponseEntity> onChannelSelected,
                              Consumer<String> onChunk, Consumer<Throwable> onError, Runnable onComplete) {
        ProxyResponseEntity result;
        try {
            result = dispatch(request, plan, onChannelSelected, onChunk);
        } catch (BillingException e) {
            onError.accept(e);
            return;
        }
        if (result.isSuccess()) {
            onComplete.run();
        } else {
            onError.accept(new UpstreamHttpException(httpStatus(result), result.getErrorCode(),
                    result.getParameter(), result.getRequestId()));
        }
    }

    private static int httpStatus(ProxyResponseEntity result) {
        return result.getStatusCode() > 0 ? result.getStatusCode() : 502;
    }

    private ProxyResponseEntity dispatch(ProxyRequestEntity source, RoutePlanVO plan,
                                         Consumer<ProxyResponseEntity> onSelected, Consumer<String> sink) {
        if (plan == null || plan.isEmpty()) return failure(503, "no_available_channel");
        var candidates = plan.getAttempts().stream()
                .filter(route -> ProtocolRoute.supports(source, route.getChannel())).toList();
        if (candidates.isEmpty()) return failure(501, "unsupported_endpoint");
        for (int index = 0; index < candidates.size(); index++) {
            DispatchResultVO route = candidates.get(index);
            ChannelEntity channel = effectiveChannel(route);
            IChannelAdaptor adaptor = adaptorMap.get(channel.getType().getValue());
            ProtocolRoute prepared;
            try {
                prepared = ProtocolRoute.prepare(source, channel, route.getUpstreamModel());
            } catch (IllegalArgumentException invalid) {
                var rejected = failure(400, "invalid_request_error");
                if (invalid.getMessage() != null && invalid.getMessage().matches(
                        "messages|model|tools|tool_choice|system|thinking|top_k|top_p|temperature|output_config|output_format"
                                + "|mcp_servers|context_management|container|service_tier|stop_sequences|max_tokens|stream")) {
                    rejected.setParameter(invalid.getMessage());
                }
                return rejected;
            }
            ProxyRequestEntity wire = prepared.wire();
            StreamState stream = sink == null ? null : new StreamState(sink, prepared.convertMessages(), source.getModel());
            long started = System.nanoTime();
            ProxyResponseEntity result;
            if (adaptor == null) {
                result = failure(502, "missing_adaptor");
            } else {
                BillingService.Attempt charge = wire.getBillingQuote() == null ? null : billing.open(wire.getBillingQuote());
                try {
                    if (stream != null) {
                        if (onSelected != null) onSelected.accept(identify(new ProxyResponseEntity(), channel, wire, index));
                        result = stream.send(adaptor, channel, wire, charge);
                    } else {
                        result = adaptor.forward(channel, wire);
                        if (result == null) result = failure(502, "empty_response");
                        if (charge != null && result.isSuccess()) charge.observe(result.getBody());
                        if (result.isSuccess() && prepared.convertMessages()) {
                            // A malformed provider response may still represent a billed generation.
                            if (charge != null) charge.settle(true, false);
                            try {
                                result.setBody(prepared.clientBody(result.getBody(), source.getModel()));
                            } catch (RuntimeException invalid) {
                                result.setSuccess(false);
                                result.setStatusCode(502);
                                result.setBody(null);
                                result.setErrorCode("invalid_upstream_response");
                            }
                        }
                    }
                    if (charge != null) {
                        boolean rejected = result.getStatusCode() >= 400 && result.getStatusCode() < 500
                                && (stream == null || !stream.started);
                        charge.settle(result.isSuccess(), rejected);
                    }
                } finally {
                    if (charge != null) charge.settle(false, false);
                }
            }

            identify(result, channel, wire, index);
            boolean output = stream != null && stream.started;
            boolean retry = !result.isSuccess() && retryable(result.getStatusCode(), output);
            int status = httpStatus(result);
            String protocol = switch (ProtocolRoute.endpoint(source)) {
                case MESSAGES, CHAT, RESPONSES -> source.getProtocolType();
                default -> source.getEndpoint().name().toLowerCase(java.util.Locale.ROOT);
            };
            if (wire.getModelTestType() != null) protocol = wire.getModelTestType().getValue();
            ChannelAttempt attempt = new ChannelAttempt(index + 1, channel.getId(), channel.getName(), wire.getModel(),
                    protocol, stream != null, status, result.getErrorCode(), result.getParameter(),
                    result.getRequestId(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started),
                    retry, false, output, prepared.adjustments());
            // A candidate can be denied by billing before dispatch. Only count observed attempts.
            var history = source.getAttempts();
            if (index > 0) history.set(index - 1, history.get(index - 1).followedByAnotherAttempt());
            history.add(attempt);
            log.info("Gateway trace={} attempt={} channel={} status={} code={} param={} retryable={} elapsedMs={}",
                    source.getTraceId(), attempt.sequence(), attempt.channelId(), status, attempt.errorCode(),
                    attempt.parameter(), retry, attempt.durationMs());
            if (!retry || index + 1 == candidates.size()) {
                if (stream != null && adaptor == null && onSelected != null) onSelected.accept(result);
                return result;
            }
        }
        throw new IllegalStateException("Route plan changed during dispatch");
    }

    private static ProxyResponseEntity identify(ProxyResponseEntity result, ChannelEntity channel,
                                                ProxyRequestEntity wire, int index) {
        result.setChannelId(channel.getId());
        result.setChannelName(channel.getName());
        result.setUpstreamModel(wire.getModel());
        result.setRetry(index > 0);
        return result;
    }

    private static ProxyResponseEntity failure(int status, String code) {
        return ProxyResponseEntity.builder().success(false).statusCode(status).errorCode(code)
                .errorMessage("Gateway request failed: " + code).build();
    }

    /** The synchronous adaptor owns the HTTP connection. Dispatch resumes only after it closes. */
    private static final class StreamState {
        private final Consumer<String> sink;
        private final AnthropicStreamConverter converter;
        private boolean started;
        private boolean complete;
        private Throwable error;

        StreamState(Consumer<String> sink, boolean convert, String model) {
            this.sink = sink;
            converter = convert ? new AnthropicStreamConverter(model, this::emit) : null;
        }

        private void emit(String data) {
            started = true;
            sink.accept(data);
        }

        ProxyResponseEntity send(IChannelAdaptor adaptor, ChannelEntity channel, ProxyRequestEntity wire,
                                 BillingService.Attempt charge) {
            try {
                adaptor.forwardStream(channel, wire, data -> {
                    if (charge != null) charge.observe(data);
                    if (converter == null) emit(data);
                    else converter.accept(data);
                }, cause -> error = cause, () -> complete = true);
                if (converter != null && complete && error == null) converter.finish();
            } catch (RuntimeException e) {
                error = e;
            }
            if (error instanceof UpstreamHttpException http) {
                return ProxyResponseEntity.builder().statusCode(http.status()).errorCode(http.errorCode())
                        .parameter(http.parameter()).requestId(http.requestId()).build();
            }
            if (error instanceof java.util.concurrent.CancellationException) {
                var result = failure(499, "client_disconnected");
                result.setRequestId(wire.getUpstreamRequestId());
                return result;
            }
            if (error != null || !complete || !started) {
                String code = error instanceof java.net.SocketTimeoutException ? "upstream_timeout"
                        : error instanceof IOException ? "upstream_unavailable" : "invalid_stream";
                var result = failure(502, code);
                result.setRequestId(wire.getUpstreamRequestId());
                return result;
            }
            return ProxyResponseEntity.builder().statusCode(200).success(true)
                    .requestId(wire.getUpstreamRequestId()).build();
        }
    }

    /**
     * 生效渠道：多 Key 池选中了上游 Key 时，以浅拷贝覆盖 apiKey，
     * 避免并发请求间共享的 ChannelEntity 被篡改。
     */
    private ChannelEntity effectiveChannel(DispatchResultVO attempt) {
        ChannelEntity channel = attempt.getChannel();
        if (attempt.getUpstreamApiKey() == null) {
            return channel;
        }
        return ChannelEntity.builder()
                .id(channel.getId())
                .name(channel.getName())
                .type(channel.getType())
                .baseUrl(channel.getBaseUrl())
                .apiKey(attempt.getUpstreamApiKey())
                .models(channel.getModels())
                .status(channel.getStatus())
                .priority(channel.getPriority())
                .weight(channel.getWeight())
                .config(channel.getConfig())
                .modelMapping(channel.getModelMapping())
                .lastTestAt(channel.getLastTestAt())
                .lastTestOk(channel.getLastTestOk())
                .createdAt(channel.getCreatedAt())
                .updatedAt(channel.getUpdatedAt())
                .build();
    }
}
