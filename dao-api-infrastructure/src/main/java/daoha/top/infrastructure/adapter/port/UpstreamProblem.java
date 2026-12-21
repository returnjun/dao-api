package daoha.top.infrastructure.adapter.port;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import daoha.top.domain.gateway.model.valobj.UpstreamHttpException;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** 只提取约定的机器可读字段。错误消息、任意字段名和错误原文均不得进入异常或请求日志。 */
record UpstreamProblem(int status, String errorCode, String parameter) {
    static final int MAX_ERROR_BYTES = 32 * 1024;

    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();
    private static final Pattern REQUEST_ID = Pattern.compile(
            "req[_-][a-zA-Z0-9]{8,64}|[a-fA-F0-9]{32}|[a-fA-F0-9]{8}(?:-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}");
    private static final Set<String> PARAMETERS = Set.of(
            "model", "input", "messages", "instructions", "prompt", "stream", "stream_options",
            "stream_options.include_usage", "response_format", "response_format.type", "response_format.json_schema",
            "response_format.json_schema.schema", "response_format.json_schema.strict", "response_format.json_schema.name",
            "text", "text.format", "text.format.type", "text.format.schema", "text.format.strict", "text.format.name",
            "text.verbosity", "tools", "tool_choice", "parallel_tool_calls",
            "functions", "function_call", "reasoning", "reasoning.effort", "reasoning_effort", "thinking",
            "temperature", "top_p", "logprobs", "top_logprobs", "n", "stop", "seed", "frequency_penalty",
            "presence_penalty", "max_tokens", "max_completion_tokens", "max_output_tokens", "service_tier",
            "store", "previous_response_id", "truncation", "include", "user");
    private static final Pattern INDEXED_PARAMETER = Pattern.compile(
            "(?:messages|tools|input)\\[[0-9]{1,5}\\](?:\\.(?:role|type|content|function|name|parameters|arguments"
                    + "|tool_calls|tool_call_id|call_id|strict|output)(?:\\[[0-9]{1,5}\\])?){0,4}");

    static String requestId(String value, String credential) {
        if (value == null || value.length() > 68 || !REQUEST_ID.matcher(value).matches()) return null;
        if (credential != null && !credential.isBlank() && value.contains(credential)) return null;
        return value;
    }

    static UpstreamProblem http(int status, String body) {
        JsonNode root = parse(body != null && body.length() <= MAX_ERROR_BYTES ? body : null);
        return extract(status, root);
    }

    /** HTTP 200 也可能携带错误事件。仅检测协议封套，不将工具参数或生成内容当作错误。 */
    static UpstreamProblem embedded(String event, String data) {
        boolean failed = "error".equals(event) || "response.failed".equals(event);
        if (!failed && (data == null || (!data.contains("\"error\"") && !data.contains("\"response.failed\"")))) {
            return null;
        }
        JsonNode root = parse(data);
        String type = root.path("type").textValue();
        if (!failed && !"error".equals(type) && !"response.failed".equals(type) && !root.hasNonNull("error")) {
            return null;
        }
        return extract(0, root);
    }

    static JsonNode parse(String data) {
        if (data != null) {
            try {
                JsonNode root = JSON.readTree(data);
                if (root != null && root.isObject()) return root;
            } catch (JsonProcessingException ignored) {
                // 解析异常可能包含上游原文，丢弃异常，仅保留状态。
            }
        }
        return MissingNode.getInstance();
    }

    private static UpstreamProblem extract(int status, JsonNode root) {
        JsonNode error = root.path("error");
        if (!error.isObject()) error = root.path("response").path("error");
        if (!error.isObject()) error = root;

        String code = allowedCode(error.path("code"));
        if (code == null) code = allowedCode(error.path("type"));
        if (code == null) code = allowedCode(error.path("status"));
        if (code == null) code = status == 0 ? "upstream_stream_error" : "upstream_http_error";

        String parameter = error.path("param").textValue();
        if (parameter == null || parameter.length() > 96 ||
                !(PARAMETERS.contains(parameter) || INDEXED_PARAMETER.matcher(parameter).matches())) {
            parameter = null;
        }
        if (status == 0) {
            int explicit = error.path("status_code").asInt(error.path("status").asInt(error.path("code").asInt(0)));
            status = explicit >= 400 && explicit <= 599 ? explicit : statusFor(code);
        }
        return new UpstreamProblem(status, code, parameter);
    }

    private static String allowedCode(JsonNode node) {
        String value = node.textValue();
        if (value == null || value.length() > 48) return null;
        String code = value.toLowerCase(Locale.ROOT);
        return statusFor(code) != 0 ? code : null;
    }

    /** 没有 HTTP 失败状态的事件仅按已知协议错误分类。 */
    private static int statusFor(String code) {
        return switch (code) {
            case "unsupported_parameter", "unsupported_value", "unknown_parameter", "invalid_parameter",
                 "missing_required_parameter", "invalid_value", "invalid_type", "invalid_json",
                 "invalid_json_schema", "invalid_schema", "invalid_response_format", "invalid_function_parameters",
                 "invalid_tool_calls", "invalid_tool_call", "invalid_tool_choice", "invalid_tool_output",
                 "invalid_request_error", "invalid_request", "invalid_argument", "invalid_prompt",
                 "context_length_exceeded", "content_filter", "content_policy_violation", "model_not_supported" -> 400;
            case "invalid_api_key", "authentication_error", "unauthenticated" -> 401;
            case "permission_denied", "permission_error", "access_denied", "unsupported_country_region_territory" -> 403;
            case "model_not_found", "not_found_error", "not_found" -> 404;
            case "request_too_large", "request_too_large_error" -> 413;
            case "rate_limit_error", "rate_limit_exceeded", "slow_down", "too_many_requests", "resource_exhausted",
                 "insufficient_quota", "quota_exceeded", "weekly_quota_exceeded", "daily_quota_exceeded",
                 "monthly_quota_exceeded", "credit_balance_exhausted", "billing_hard_limit_reached",
                 "organization_spend_limit_exceeded", "project_spend_limit_exceeded", "api_key_spend_limit_exceeded",
                 "organization_usage_limit_exceeded" -> 429;
            case "api_error", "server_error", "internal_server_error", "internal" -> 500;
            case "upstream_stream_error" -> 502;
            case "server_is_overloaded", "overloaded_error", "service_unavailable", "unavailable" -> 503;
            default -> 0;
        };
    }

    UpstreamHttpException exception(String requestId) {
        return new UpstreamHttpException(status, errorCode, parameter, requestId);
    }
}
