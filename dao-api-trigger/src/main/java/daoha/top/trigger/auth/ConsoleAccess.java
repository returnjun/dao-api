package daoha.top.trigger.auth;

import daoha.top.trigger.http.admin.GuestCatalogController;
import daoha.top.trigger.http.admin.LoginController;
import daoha.top.trigger.http.gateway.GatewayController;
import daoha.top.domain.channel.model.entity.ApiKeyEntity;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.web.servlet.error.ErrorController;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.util.UrlPathHelper;

import java.io.IOException;

/** 授权按 Spring 实际选中的控制器执行，新增管理操作默认只允许管理员。 */
@Configuration
public class ConsoleAccess implements WebMvcConfigurer, HandlerInterceptor {

    private final DeploymentAccess access;

    public ConsoleAccess(DeploymentAccess access) {
        this.access = access;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
        String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
        ConsoleSession role = ConsoleSession.role(request);
        if (handler instanceof HandlerMethod method) {
            Class<?> type = method.getBeanType();
            if (ErrorController.class.isAssignableFrom(type)) return true;
            // 路径边界外再按实际 Handler 复核，业务接口不能与管理会话互相授权。
            boolean gateway = type == GatewayController.class && !"health".equals(method.getMethod().getName());
            if (access.privateMode()) {
                boolean client = access.isClient(request.getRemoteAddr());
                if (client != gateway || type == GuestCatalogController.class
                        || (type == LoginController.class && "guest".equals(method.getMethod().getName()))) {
                    request.setAttribute("daoapi.denial", "NETWORK_FORBIDDEN");
                    response.setStatus(403);
                    return false;
                }
            }
            if (gateway) {
                if (!access.privateMode() && isRead(request) && "/v1/models".equals(path)) return true;
                // 以实际匹配的控制器为准，确保新增数据面入口或路径别名不会绕过凭证校验。
                if (role != ConsoleSession.GUEST && request.getAttribute("apiKeyEntity") instanceof ApiKeyEntity) {
                    return true;
                }
                request.setAttribute("daoapi.denial", role == ConsoleSession.GUEST ? "GUEST_FORBIDDEN" : "KEY_MISSING");
                return deny(response, role);
            }
            if (type == GatewayController.class && "/health".equals(path) && isRead(request)) return true;
            response.setHeader("Cache-Control", "no-store");
            if (type == LoginController.class || role == ConsoleSession.ADMIN) return true;
            if (role == ConsoleSession.GUEST && type == GuestCatalogController.class && isRead(request)) return true;
            request.setAttribute("daoapi.denial", role == ConsoleSession.GUEST ? "GUEST_FORBIDDEN" : "SESSION_REQUIRED");
            return deny(response, role);
        }

        if (access.privateMode() && access.isClient(request.getRemoteAddr())) {
            request.setAttribute("daoapi.denial", "NETWORK_FORBIDDEN");
            response.setStatus(403);
            return false;
        }
        boolean home = path.equals("/") || path.equals("/index.html");
        boolean guestPage = path.equals("/guest.html");
        if (home || guestPage || path.equals("/login.html")) {
            response.setHeader("Cache-Control", "no-store");
        } else if (path.startsWith("/js/") || path.startsWith("/css/")) {
            // 资源路径不带版本号。每次复用前校验 Last-Modified，未变更时仍可返回 304。
            response.setHeader("Cache-Control", "no-cache");
        }
        if ((home || guestPage) && role == null) {
            response.sendRedirect(request.getContextPath() + "/login.html");
            return false;
        }
        if (home && role == ConsoleSession.GUEST) {
            response.sendRedirect(request.getContextPath() + "/guest.html");
            return false;
        }
        return true;
    }

    private boolean isRead(HttpServletRequest request) {
        return "GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod());
    }

    public static boolean deny(HttpServletResponse response, ConsoleSession role) throws IOException {
        boolean guest = role == ConsoleSession.GUEST;
        response.setStatus(guest ? HttpServletResponse.SC_FORBIDDEN : HttpServletResponse.SC_UNAUTHORIZED);
        response.setHeader("Cache-Control", "no-store");
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(guest
                ? "{\"code\":\"0008\",\"info\":\"游客仅可查看模型目录\",\"data\":null}"
                : "{\"code\":\"0008\",\"info\":\"未登录或登录已过期\",\"data\":null}");
        return false;
    }
}
