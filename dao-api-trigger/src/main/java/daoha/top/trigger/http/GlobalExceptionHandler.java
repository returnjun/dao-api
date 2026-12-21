package daoha.top.trigger.http;

import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import daoha.top.api.response.Response;
import daoha.top.types.enums.ResponseCode;
import daoha.top.types.exception.AppException;

/**
 * 全局异常处理。
 * <p>
 * 将应用异常与未知异常统一转换为标准 {@link Response}，避免在各 Controller 中重复拼装错误响应。
 *
 * @author daohaha
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(AppException.class)
    public Response<Void> handleAppException(AppException e) {
        log.warn("应用异常 code={}", e.getCode());
        return Response.<Void>builder()
                .code(e.getCode())
                .info(e.getInfo() != null ? e.getInfo() : e.getMessage())
                .build();
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public Response<Void> handleIllegalArgument(IllegalArgumentException e) {
        log.warn("参数异常 type={}", e.getClass().getSimpleName());
        return Response.fail(ResponseCode.ILLEGAL_PARAMETER, e.getMessage());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<?> handleException(Exception e) {
        if (e instanceof ErrorResponse error) {
            return ResponseEntity.status(error.getStatusCode()).body(error.getBody());
        }
        // SQL、JSON 解析与网络错误中可能带有完整参数和凭据，日志仅保留类型和定位点。
        var source = java.util.Arrays.stream(e.getStackTrace())
                .filter(frame -> frame.getClassName().startsWith("daoha.top.")).findFirst().orElse(null);
        log.error("未捕获异常 type={} source={}", e.getClass().getSimpleName(), source);
        return ResponseEntity.internalServerError()
                .body(Response.fail(ResponseCode.UN_ERROR, "服务器内部错误"));
    }
}
