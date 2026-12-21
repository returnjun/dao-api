package daoha.top.domain.gateway.model.valobj;

import lombok.Getter;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 模型连通性测试使用的固定请求，测试方只选择模型和调用方式。 */
@Getter
public enum ModelTestTypeVO {
    CHAT("chat"),
    RESPONSES("responses"),
    EMBEDDINGS("embeddings"),
    RERANK("rerank"),
    MODERATION("moderation"),
    IMAGE("image");

    public static final String CHAT_PROMPT = "Reply with only OK.";
    public static final String SAMPLE_TEXT = "Hello";
    public static final int OUTPUT_LIMIT = 256;

    private final String value;

    ModelTestTypeVO(String value) {
        this.value = value;
    }

    public static ModelTestTypeVO fromValue(String value) {
        for (ModelTestTypeVO type : values()) {
            if (type.value.equals(value)) {
                return type;
            }
        }
        return null;
    }

    public Map<String, Object> createBody(String model) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        switch (this) {
            case CHAT -> {
                body.put("messages", List.of(Map.of("role", "user", "content", CHAT_PROMPT)));
                body.put("max_tokens", OUTPUT_LIMIT);
            }
            case RESPONSES -> {
                body.put("input", CHAT_PROMPT);
                body.put("store", false);
                body.put("max_output_tokens", OUTPUT_LIMIT);
            }
            case EMBEDDINGS, MODERATION -> body.put("input", SAMPLE_TEXT);
            case RERANK -> {
                body.put("query", SAMPLE_TEXT);
                body.put("documents", List.of(SAMPLE_TEXT));
            }
            case IMAGE -> {
                body.put("prompt", "A solid blue square on a white background.");
                body.put("n", 1);
            }
        }
        return body;
    }
}
