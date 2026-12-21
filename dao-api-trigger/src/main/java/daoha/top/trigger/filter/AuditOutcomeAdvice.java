package daoha.top.trigger.filter;

import daoha.top.api.dto.*;
import daoha.top.api.response.Response;
import daoha.top.trigger.http.admin.ApiKeyController;
import daoha.top.types.enums.ResponseCode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

import java.lang.reflect.Type;
import java.util.List;

/** 只提取类型明确的实体 ID 与业务结果，不复制或序列化请求、响应和 SSE 内容。 */
@RestControllerAdvice
public class AuditOutcomeAdvice extends RequestBodyAdviceAdapter implements ResponseBodyAdvice<Object> {
    static final String FAILURE = AuditOutcomeAdvice.class.getName() + ".failure";
    static final String TARGET = AuditOutcomeAdvice.class.getName() + ".target";
    private final HttpServletRequest request;

    public AuditOutcomeAdvice(HttpServletRequest request) {
        this.request = request;
    }

    @Override
    public boolean supports(MethodParameter parameter, Type targetType, Class<? extends HttpMessageConverter<?>> converter) {
        return targetType == ApiKeyDTO.class || targetType == ChannelApiKeyDTO.class;
    }

    @Override
    public Object afterBodyRead(Object body, HttpInputMessage input, MethodParameter parameter, Type targetType,
                                Class<? extends HttpMessageConverter<?>> converter) {
        // 兼容旧版 PUT /api-keys 和 PUT /channels/keys，最终以路径 ID 优先。
        if ("PUT".equals(request.getMethod())) identify(body);
        return body;
    }

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converter) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter type, MediaType media,
                                  Class<? extends HttpMessageConverter<?>> converter,
                                  ServerHttpRequest input, ServerHttpResponse output) {
        if (body instanceof Response<?> || body instanceof TestModelResultDTO) {
            Object data = body instanceof Response<?> response ? response.getData() : body;
            String failure = failure(body);
            if (failure != null) request.setAttribute(FAILURE, failure);
            if ("POST".equals(request.getMethod()) || "PUT".equals(request.getMethod())) identify(data);
        }
        return body;
    }

    static String failure(Object body) {
        if (body instanceof Response<?> response) {
            if (!ResponseCode.SUCCESS.getCode().equals(response.getCode())) return "BUSINESS_ERROR";
            body = response.getData();
        }
        if (body == null) return "NO_DATA";
        if (Boolean.FALSE.equals(body)) return "NOT_APPLIED";
        if (body instanceof TestModelResultDTO test && !test.isSuccess()) return "MODEL_TEST_FAILED";
        if (body instanceof TestChannelResultDTO test && !test.isSuccess()) return "CHANNEL_TEST_FAILED";
        if (body instanceof ModelSyncResultDTO sync && !sync.success()) return "SYNC_FAILED";
        if (body instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof TestChannelResultDTO
                && list.stream().anyMatch(item -> item instanceof TestChannelResultDTO test && !test.isSuccess())) {
            return "PROBE_FAILED";
        }
        if (body instanceof ChannelImportResultDTO result && result.getSkipped() > 0
                && result.getImported() + result.getUpdated() == 0) return "IMPORT_SKIPPED";
        return null;
    }

    private void identify(Object data) {
        String id;
        if (data instanceof ChannelDTO dto) id = dto.getId();
        else if (data instanceof ApiKeyDTO dto) id = dto.getId();
        else if (data instanceof ChannelApiKeyDTO dto) id = dto.getId();
        else if (data instanceof SecurityCustomRuleDTO dto) id = dto.getId();
        else if (data instanceof PromptTemplateDTO dto) id = dto.getId();
        else if (data instanceof TestModelResultDTO dto) id = dto.getChannelId();
        else if (data instanceof ApiKeyController.ModelPriceDTO dto) id = dto.model();
        else return;
        if (id != null) request.setAttribute(TARGET, AuditEventFilter.safeId(id));
    }
}
