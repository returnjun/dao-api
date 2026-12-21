package daoha.top.config;

import daoha.top.trigger.auth.DeploymentAccess;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

/**
 * @author daohaha
 */
@Configuration
public class CorsConfig {

    @Bean
    public FilterRegistrationBean<CorsFilter> corsFilter(DeploymentAccess access) {
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        // 所有管理接口均使用浏览器会话。新接口默认同源，不继承下方的网关跨域策略。
        source.registerCorsConfiguration("/api/v1/**", new CorsConfiguration());
        CorsConfiguration config = new CorsConfiguration();
        if (!access.privateMode()) {
            config.addAllowedOriginPattern("*");
            config.addAllowedHeader("*");
            config.addAllowedMethod("*");
            config.setMaxAge(3600L);
        }
        source.registerCorsConfiguration("/**", config);
        var registration = new FilterRegistrationBean<>(new CorsFilter(source));
        // 在读取凭证和请求体之前拒绝管理端跨域访问，同时让网关合法的预检正常返回。
        registration.setOrder(0);
        return registration;
    }
}
