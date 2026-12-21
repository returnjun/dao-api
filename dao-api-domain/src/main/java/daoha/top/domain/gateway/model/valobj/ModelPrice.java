package daoha.top.domain.gateway.model.valobj;

import java.math.BigDecimal;

/** 网关对外模型的美元计价，输入与输出分别按百万 Token 定价。 */
public record ModelPrice(String model, BigDecimal inputUsdPerMillion, BigDecimal outputUsdPerMillion,
                         Integer maxInputTokens, Integer maxOutputTokens) {

    public ModelPrice {
        if (model == null || model.isBlank() || model.length() > 255) {
            throw new IllegalArgumentException("请输入不超过 255 个字符的模型名称");
        }
        model = model.trim();
        validateRate(inputUsdPerMillion);
        validateRate(outputUsdPerMillion);
        if (maxInputTokens == null || maxInputTokens <= 0 || maxOutputTokens == null || maxOutputTokens <= 0) {
            throw new IllegalArgumentException("模型的输入和输出 Token 上限必须为正整数");
        }
    }

    private static void validateRate(BigDecimal rate) {
        if (rate == null || rate.signum() < 0 || rate.stripTrailingZeros().scale() > 6
                || rate.compareTo(BigDecimal.valueOf(1_000_000_000_000L)) >= 0) {
            throw new IllegalArgumentException("美元单价必须是非负数，最多保留 6 位小数");
        }
    }

    public BigDecimal cost(long inputTokens, long outputTokens) {
        return inputUsdPerMillion.multiply(BigDecimal.valueOf(inputTokens))
                .add(outputUsdPerMillion.multiply(BigDecimal.valueOf(outputTokens))).movePointLeft(6);
    }
}
