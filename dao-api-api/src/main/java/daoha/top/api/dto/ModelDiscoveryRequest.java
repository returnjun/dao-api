package daoha.top.api.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 新渠道仅使用本次输入的凭据，不接受已有渠道 ID 或自定义请求头。 */
public record ModelDiscoveryRequest(String type, String baseUrl,
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY) String apiKey) {
    @Override public String toString() { return "ModelDiscoveryRequest[redacted]"; }
}
