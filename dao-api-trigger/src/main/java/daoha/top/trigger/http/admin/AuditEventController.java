package daoha.top.trigger.http.admin;

import daoha.top.api.IAuditEventService;
import daoha.top.api.dto.AuditEventDTO;
import daoha.top.api.response.Response;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 由 ConsoleAccess 按管理控制器统一执行管理员权限校验。 */
@RestController
public class AuditEventController {
    private final IAuditEventService audit;

    public AuditEventController(IAuditEventService audit) {
        this.audit = audit;
    }

    @GetMapping("/api/v1/security/events")
    public Response<List<AuditEventDTO>> events(@RequestParam(defaultValue = "1") int page,
                                                @RequestParam(defaultValue = "20") int size) {
        return Response.success(audit.listEvents(page, size));
    }
}
