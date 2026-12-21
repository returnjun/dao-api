package daoha.top.trigger.http.admin;

import daoha.top.api.response.Response;
import daoha.top.trigger.auth.ConsoleSession;
import daoha.top.trigger.auth.DeploymentAccess;
import daoha.top.trigger.auth.LoginThrottle;
import daoha.top.types.enums.ResponseCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class LoginController {

    private final String adminUsername;
    private final String adminPassword;
    private final LoginThrottle throttle;
    private final DeploymentAccess access;

    public LoginController(@Value("${daoapi.admin.username:admin}") String adminUsername,
                           @Value("${daoapi.admin.password:}") String adminPassword, LoginThrottle throttle,
                           DeploymentAccess access) {
        this.access = access;
        this.adminUsername = adminUsername;
        this.adminPassword = adminPassword;
        this.throttle = throttle;
    }

    @GetMapping("/console/config")
    public Response<Map<String, Object>> config() {
        return Response.success(Map.of("privateMode", access.privateMode(),
                "guestEnabled", !access.privateMode(), "gatewayBaseUrl", access.gatewayBaseUrl()));
    }

    @PostMapping("/login")
    public Response<Map<String, Object>> login(@RequestBody Map<String, String> body, HttpServletRequest request,
                                               HttpServletResponse response) {
        String ip = request.getRemoteAddr();
        if (!throttle.tryAcquire(ip)) {
            response.setStatus(429);
            response.setHeader("Retry-After", "60");
            request.setAttribute("daoapi.denial", "LOGIN_RATE_LIMIT");
            return Response.fail(ResponseCode.UNAUTHORIZED, "登录尝试过于频繁，请一分钟后再试");
        }
        String password = body.get("password");
        if (!adminPassword.isBlank() && adminUsername.equals(body.get("username")) && password != null
                && MessageDigest.isEqual(adminPassword.getBytes(StandardCharsets.UTF_8), password.getBytes(StandardCharsets.UTF_8))) {
            throttle.reset(ip);
            ConsoleSession.ADMIN.start(request);
            return identity(ConsoleSession.ADMIN);
        }
        return Response.fail(ResponseCode.UNAUTHORIZED, "用户名或密码错误");
    }

    @PostMapping("/auth/guest")
    public Response<Map<String, Object>> guest(HttpServletRequest request) {
        ConsoleSession.GUEST.start(request);
        return identity(ConsoleSession.GUEST);
    }

    @PostMapping("/logout")
    public Response<Boolean> logout(HttpServletRequest request) {
        ConsoleSession.clear(request);
        return Response.success(true);
    }

    @GetMapping("/auth/check")
    public Response<Map<String, Object>> checkAuth(HttpServletRequest request) {
        ConsoleSession role = ConsoleSession.role(request);
        return role == null ? Response.fail(ResponseCode.UNAUTHORIZED, "未登录") : identity(role);
    }

    private Response<Map<String, Object>> identity(ConsoleSession role) {
        boolean admin = role == ConsoleSession.ADMIN;
        return Response.success(Map.of("username", admin ? adminUsername : "游客",
                "role", admin ? "admin" : "guest", "authenticated", true));
    }
}
