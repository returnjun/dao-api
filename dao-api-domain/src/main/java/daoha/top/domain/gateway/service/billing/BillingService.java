package daoha.top.domain.gateway.service.billing;

import com.alibaba.fastjson.JSONObject;
import daoha.top.domain.channel.model.entity.ApiKeyEntity;
import daoha.top.domain.gateway.adapter.repository.IBillingRepository;
import daoha.top.domain.gateway.model.entity.ProxyRequestEntity;
import daoha.top.domain.gateway.model.valobj.BillingQuote;
import daoha.top.domain.gateway.model.valobj.ModelPrice;
import daoha.top.domain.gateway.model.valobj.ModelTestTypeVO;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
public class BillingService {
    private static final BigDecimal MONEY_LIMIT = new BigDecimal("1000000000000000000");
    private final IBillingRepository repository;

    public BillingService(IBillingRepository repository) {
        this.repository = repository;
    }

    public List<ModelPrice> listModelPrices() {
        return repository.listModelPrices();
    }

    public void saveModelPrice(ModelPrice price) {
        repository.saveModelPrice(price);
    }

    public static void validateBudget(BigDecimal budget) {
        if (budget != null && (budget.signum() < 0 || budget.stripTrailingZeros().scale() > 12
                || budget.compareTo(MONEY_LIMIT) >= 0)) {
            throw new IllegalArgumentException("美元预算必须是非负数，最多保留 12 位小数");
        }
    }

    public BillingQuote quote(ApiKeyEntity key, ProxyRequestEntity request, String path) {
        if (key == null) return null;
        boolean limited = key.hasUsdBudget();
        ModelTestTypeVO test = request.getModelTestType();
        boolean inputOnly = test == ModelTestTypeVO.EMBEDDINGS || "/v1/embeddings".equals(path);
        boolean responses = test == ModelTestTypeVO.RESPONSES || "/v1/responses".equals(path);
        boolean chat = test == ModelTestTypeVO.CHAT || "/v1/chat/completions".equals(path);
        boolean messages = "/v1/messages".equals(path);
        if (!(inputOnly || responses || chat || messages || "/v1/completions".equals(path))) {
            if (limited) {
                throw new BillingException(403, "budget_unsupported", "This endpoint does not support the key's USD budget");
            }
            return null;
        }
        ModelPrice price = repository.getModelPrice(request.getModel());
        if (price == null || !price.model().equals(request.getModel())) {
            if (limited) {
                throw new BillingException(403, "model_price_missing", "Configure a USD price for this model before using a budgeted API key");
            }
            return null;
        }

        BigDecimal reserve = null;
        if (limited) {
            JSONObject body = (JSONObject) request.getBody();
            long output = inputOnly ? 0 : cappedOutput(body, price, responses, chat);
            reserve = price.cost(price.maxInputTokens(), output);
            if (chat && request.isStream()) {
                Object options = body.get("stream_options");
                if (options != null && !(options instanceof JSONObject)) {
                    throw new BillingException(400, "invalid_request_error", "stream_options must be an object");
                }
                JSONObject streamOptions = options == null ? new JSONObject() : (JSONObject) options;
                streamOptions.put("include_usage", true);
                body.put("stream_options", streamOptions);
            }
        }
        return new BillingQuote(key.getId(), price, reserve, inputOnly);
    }

    private long cappedOutput(JSONObject body, ModelPrice price, boolean responses, boolean chat) {
        String outputField = responses ? "max_output_tokens"
                : chat && body.get("max_completion_tokens") != null ? "max_completion_tokens" : "max_tokens";
        int output = positiveInt(body.get(outputField), price.maxOutputTokens(), outputField);
        if (output > price.maxOutputTokens()) {
            throw new BillingException(400, "invalid_request_error",
                    outputField + " exceeds the configured per-request limit of " + price.maxOutputTokens());
        }
        if (chat && body.get("max_tokens") != null && body.get("max_completion_tokens") != null) {
            throw new BillingException(400, "invalid_request_error", "Use one output token limit field");
        }
        body.put(outputField, output);
        int count = positiveInt(body.get("n"), 1, "n");
        int bestOf = positiveInt(body.get("best_of"), 1, "best_of");
        return (long) output * Math.max(count, bestOf);
    }

    private int positiveInt(Object value, int fallback, String field) {
        if (value == null) return fallback;
        try {
            if (value instanceof Number number) {
                int integer = new BigDecimal(number.toString()).intValueExact();
                if (integer > 0) return integer;
            }
        } catch (ArithmeticException | NumberFormatException ignored) {}
        throw new BillingException(400, "invalid_request_error", field + " must be a positive integer");
    }

    public Attempt open(BillingQuote quote) {
        if (quote.limited() && quote.reservedUsd().signum() > 0) {
            try {
                if (quote.reservedUsd().compareTo(MONEY_LIMIT) < 0
                        && repository.reserve(quote.apiKeyId(), quote.reservedUsd())) {
                    return new Attempt(quote);
                }
            } catch (RuntimeException e) {
                log.error("Could not reserve USD budget for API key id={}", quote.apiKeyId(), e);
                throw new BillingException(503, "billing_unavailable", "USD budget could not be checked");
            }
            throw new BillingException(429, "budget_exceeded", "Not enough USD budget for this request");
        }
        return new Attempt(quote);
    }

    /** 失败或未报告完整 usage 时保留预扣，避免无法确认的上游用量绕过预算。 */
    public final class Attempt {
        private final BillingQuote quote;
        private final AtomicBoolean settled = new AtomicBoolean();
        private final TokenUsage usage = new TokenUsage();

        private Attempt(BillingQuote quote) {
            this.quote = quote;
        }

        public void observe(String body) {
            usage.observe(body);
        }

        public void settle(boolean completed, boolean upstreamRejected) {
            if (!settled.compareAndSet(false, true)) return;
            BigDecimal cost = completed && usage.complete(quote.inputOnly())
                    ? quote.price().cost(usage.input(), usage.output()) : null;
            BigDecimal delta;
            if (quote.limited()) {
                BigDecimal reserved = quote.reservedUsd();
                if (upstreamRejected) delta = reserved.negate();
                else if (cost == null) return;
                else {
                    delta = cost.subtract(reserved);
                    if (delta.signum() > 0) {
                        log.warn("Reported cost exceeds reservation for model={}, API key id={}",
                                quote.price().model(), quote.apiKeyId());
                    }
                }
            } else {
                if (cost == null) return;
                delta = cost;
            }
            if (delta.signum() == 0) return;
            try {
                repository.adjustSpend(quote.apiKeyId(), delta);
            } catch (RuntimeException e) {
                // 数据库异常时保留已预扣的金额。
                log.error("Could not settle USD spend for API key id={}", quote.apiKeyId(), e);
            }
        }

    }
}
