package daoha.top.trigger.auth;

import daoha.top.trigger.http.admin.GuestCatalogController;
import daoha.top.trigger.http.admin.LoginController;
import daoha.top.trigger.http.gateway.GatewayController;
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
            if (type == GatewayController.class && !path.startsWith("/api/")) {
                return role != ConsoleSession.GUEST || (isRead(request) && ("/v1/models".equals(path) || "/health".equals(path)))
                        || deny(response, role);
            }
            response.setHeader("Cache-Control", "no-store");
            if (type == LoginController.class || role == ConsoleSession.ADMIN) return true;
            if (role == ConsoleSession.GUEST && type == GuestCatalogController.class && isRead(request)) return true;
            return deny(response, role);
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
