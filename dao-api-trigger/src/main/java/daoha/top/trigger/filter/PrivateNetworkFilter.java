package daoha.top.trigger.filter;

import daoha.top.trigger.auth.DeploymentAccess;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

import java.io.IOException;

/** 在生成追踪 ID 之后、读取认证信息及请求体之前划分管理和业务入口。 */
@Component
@Order(-900)
public final class PrivateNetworkFilter extends OncePerRequestFilter {
    private final DeploymentAccess access;

    public PrivateNetworkFilter(DeploymentAccess access) { this.access = access; }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
        if (!access.permits(request.getRemoteAddr(), path)) {
            request.setAttribute("daoapi.denial", "NETWORK_FORBIDDEN");
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setHeader("Cache-Control", "no-store");
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("/v1/messages".equals(path)
                    ? daoha.top.domain.protocol.service.protocol.MessagesError.encode(403, "Forbidden",
                            (String) request.getAttribute("daoapi.traceId"))
                    : "{\"error\":{\"type\":\"access_denied\",\"message\":\"Forbidden\"}}");
            return;
        }
        if (access.privateMode()) {
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.setHeader("X-Frame-Options", "DENY");
            response.setHeader("Referrer-Policy", "no-referrer");
            response.setHeader("Content-Security-Policy", "frame-ancestors 'none'; base-uri 'self'; object-src 'none'");
            if (path.startsWith("/v1/")) response.setHeader("Cache-Control", "no-store");
        }
        chain.doFilter(request, response);
    }
}
