package daoha.top.domain.protocol.service.protocol;

import com.alibaba.fastjson.JSONObject;

/** Anthropic error envelopes must also be returned for failures before controller dispatch. */
public final class MessagesError {
    private MessagesError() {}

    public static String encode(int status, String message, String trace) {
        String type = switch (status) {
            case 401 -> "authentication_error";
            case 403 -> "permission_error";
            case 404 -> "not_found_error";
            case 413 -> "request_too_large";
            case 429 -> "rate_limit_error";
            case 504 -> "timeout_error";
            case 529 -> "overloaded_error";
            default -> status >= 500 ? "api_error" : "invalid_request_error";
        };
        JSONObject error = new JSONObject(true);
        error.put("type", type);
        error.put("message", message);
        JSONObject envelope = new JSONObject(true);
        envelope.put("type", "error");
        envelope.put("error", error);
        if (trace != null) envelope.put("request_id", trace);
        return envelope.toJSONString();
    }
}
