package daoha.top.trigger.http.admin;

import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;
import daoha.top.api.ISecurityService;
import daoha.top.api.dto.SecurityBuiltinRuleDTO;
import daoha.top.api.dto.SecurityCustomRuleDTO;
import daoha.top.api.dto.SecurityFindingDTO;
import daoha.top.api.response.Response;

import daoha.top.api.dto.SecuritySettingsDTO;
import java.util.Map;
import java.util.List;

/**
 * @author daohaha
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/security")
public class SecurityController {

    private final ISecurityService securityService;

    public SecurityController(ISecurityService securityService) {
        this.securityService = securityService;
    }

    @GetMapping("/settings")
    public Response<SecuritySettingsDTO> settings() {
        return Response.success(securityService.settings());
    }

    @PutMapping("/settings")
    public Response<SecuritySettingsDTO> saveSettings(@RequestBody SecuritySettingsDTO value) {
        return Response.success(securityService.saveSettings(value));
    }

    @GetMapping("/summary")
    public Response<Map<String, Long>> summary() {
        return Response.success(securityService.summary());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public Response<Void> invalidRule(IllegalArgumentException failure) {
        return Response.<Void>builder().code("4001").info(failure.getMessage()).build();
    }

    // ==================== 内置规则 ====================

    @GetMapping("/rules/builtin")
    public Response<List<SecurityBuiltinRuleDTO>> listBuiltinRules() {
        return Response.<List<SecurityBuiltinRuleDTO>>builder()
                .code("0000").info("成功")
                .data(securityService.listBuiltinRules())
                .build();
    }

    @PutMapping("/rules/builtin/{id}")
    public Response<Boolean> updateBuiltinRule(@PathVariable String id,
                                                @RequestBody java.util.Map<String, Object> body) {
        Object flag = body.get("enabled");
        Integer enabled = null;
        if (flag instanceof Boolean b) enabled = b ? 1 : 0;
        else if (flag instanceof Integer i) enabled = i;
        else if (flag != null) throw new IllegalArgumentException("无效的启用状态");
        if (body.get("severity") != null && !(body.get("severity") instanceof String)) {
            throw new IllegalArgumentException("无效的严重级别");
        }
        String severity = (String) body.get("severity");
        return Response.<Boolean>builder()
                .code("0000").info("成功")
                .data(securityService.updateBuiltinRule(id, enabled, severity))
                .build();
    }

    // ==================== 自定义规则 ====================

    @GetMapping("/rules/custom")
    public Response<List<SecurityCustomRuleDTO>> listCustomRules() {
        return Response.<List<SecurityCustomRuleDTO>>builder()
                .code("0000").info("成功")
                .data(securityService.listCustomRules())
                .build();
    }

    @PostMapping("/rules/custom")
    public Response<SecurityCustomRuleDTO> createCustomRule(@RequestBody SecurityCustomRuleDTO rule) {
        return Response.<SecurityCustomRuleDTO>builder()
                .code("0000").info("成功")
                .data(securityService.createCustomRule(rule))
                .build();
    }

    @PutMapping("/rules/custom/{id}")
    public Response<Boolean> updateCustomRule(@PathVariable String id, @RequestBody SecurityCustomRuleDTO rule) {
        return Response.<Boolean>builder()
                .code("0000").info("成功")
                .data(securityService.updateCustomRule(id, rule))
                .build();
    }

    @DeleteMapping("/rules/custom/{id}")
    public Response<Boolean> deleteCustomRule(@PathVariable String id) {
        return Response.<Boolean>builder()
                .code("0000").info("成功")
                .data(securityService.deleteCustomRule(id))
                .build();
    }

    // ==================== 安全发现 ====================

    @GetMapping("/findings")
    public Response<List<SecurityFindingDTO>> listFindings(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return Response.<List<SecurityFindingDTO>>builder()
                .code("0000").info("成功")
                .data(securityService.listFindings(page, size))
                .build();
    }

    @GetMapping("/findings/by-log/{logId}")
    public Response<List<SecurityFindingDTO>> getFindingsByLogId(@PathVariable String logId) {
        return Response.<List<SecurityFindingDTO>>builder()
                .code("0000").info("成功")
                .data(securityService.getFindingsByLogId(logId))
                .build();
    }
}
