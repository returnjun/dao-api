package daoha.top.trigger.http.admin;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import daoha.top.api.dto.ModelTestChannelDTO;
import daoha.top.api.dto.TestModelResultDTO;
import daoha.top.api.response.Response;
import daoha.top.cases.gateway.IProxyService;
import daoha.top.types.enums.ResponseCode;

import java.util.List;
import java.util.Map;

/** 管理台模型列表与连通性测试入口，使用管理台登录会话。 */
@RestController
@RequestMapping("/api/v1/model-tests")
public class ModelTestController {

    private final IProxyService proxyService;

    public ModelTestController(IProxyService proxyService) {
        this.proxyService = proxyService;
    }

    @GetMapping
    public ResponseEntity<Response<List<String>>> list() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Response.success(proxyService.listModels(null)));
    }

    @GetMapping("/channels")
    public ResponseEntity<Response<List<ModelTestChannelDTO>>> listChannels(HttpServletRequest request) {
        if (!LoginController.isAuthenticated(request)) {
            return unauthorized();
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Response.success(proxyService.listModelTestChannels()));
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public Object test(@RequestBody Map<String, Object> body, HttpServletRequest request, HttpServletResponse response) {
        return runTest(null, body, request, response);
    }

    @PostMapping(value = "/channels/{channelId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Object testChannelModel(@PathVariable String channelId, @RequestBody Map<String, Object> body,
                                   HttpServletRequest request, HttpServletResponse response) {
        return runTest(channelId, body, request, response);
    }

    private Object runTest(String channelId, Map<String, Object> body,
                           HttpServletRequest request, HttpServletResponse response) {
        if (!LoginController.isAuthenticated(request)) {
            return unauthorized();
        }
        Object result = channelId != null
                ? proxyService.testChannelModel(channelId, body, request, response)
                : proxyService.testModel(body, null, request, response);
        return result instanceof TestModelResultDTO testResult ? Response.success(testResult) : result;
    }

    private <T> ResponseEntity<Response<T>> unauthorized() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Response.fail(ResponseCode.UNAUTHORIZED));
    }
}
