package daoha.top.infrastructure.adapter.port;

import com.fasterxml.jackson.databind.JsonNode;

/** 按实际调用协议验证固定探测请求的返回值。错误页、空数组、占位对象和仅有推理的响应不算测试成功。 */
enum ModelTestResult {
    CHAT, RESPONSES, MESSAGES, GEMINI, EMBEDDINGS, GEMINI_EMBEDDING, RERANK, MODERATION, IMAGE;

    boolean matches(String body) {
        JsonNode root = UpstreamProblem.parse(body);
        if (!root.isObject() || root.hasNonNull("error") || root.path("success").isBoolean() && !root.path("success").asBoolean()) {
            return false;
        }
        return switch (this) {
            case CHAT -> {
                JsonNode choice = first(root, "choices");
                yield !choice.hasNonNull("error") && !"content_filter".equals(choice.path("finish_reason").asText())
                        && hasText(choice.path("message").path("content"));
            }
            case RESPONSES -> completed(root) && hasResponseText(root.path("output"));
            case MESSAGES -> "message".equals(root.path("type").asText()) && "assistant".equals(root.path("role").asText())
                    && hasText(root.path("content"));
            case GEMINI -> hasText(first(root, "candidates").path("content").path("parts"));
            case EMBEDDINGS -> vector(first(root, "data").path("embedding"));
            case GEMINI_EMBEDDING -> vector(root.path("embedding").path("values"));
            case RERANK -> {
                JsonNode hit = first(root, "results");
                yield hit.path("index").isIntegralNumber() && hit.path("index").asInt() == 0
                        && (hit.path("relevance_score").isNumber() || hit.path("score").isNumber());
            }
            case MODERATION -> first(root, "results").path("flagged").isBoolean();
            case IMAGE -> {
                JsonNode image = first(root, "data");
                yield nonBlank(image.path("url")) || nonBlank(image.path("b64_json"));
            }
        };
    }

    private static boolean completed(JsonNode item) {
        return !item.hasNonNull("status") || "completed".equals(item.path("status").asText());
    }

    private static JsonNode first(JsonNode root, String field) {
        return root.path(field).path(0);
    }

    private static boolean hasResponseText(JsonNode output) {
        if (!output.isArray()) return false;
        for (JsonNode item : output) {
            if ("message".equals(item.path("type").asText()) && completed(item) && hasText(item.path("content"))) {
                return true;
            }
        }
        return false;
    }

    private static boolean nonBlank(JsonNode value) {
        return value.isTextual() && !value.textValue().isBlank();
    }

    private static boolean hasText(JsonNode content) {
        if (!content.isArray()) return nonBlank(content);
        for (JsonNode part : content) {
            String type = part.path("type").asText("text");
            if (("text".equals(type) || "output_text".equals(type)) && !part.path("thought").asBoolean()
                    && nonBlank(part.path("text"))) return true;
        }
        return false;
    }

    private static boolean vector(JsonNode values) {
        if (!values.isArray() || values.isEmpty()) return false;
        for (JsonNode value : values) if (!value.isNumber() || !Double.isFinite(value.doubleValue())) return false;
        return true;
    }
}
