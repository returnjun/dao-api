package daoha.top.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import daoha.top.domain.security.model.valobj.SecuritySettings;
/**
 * @author daohaha
 */

@Configuration
public class SecurityConfig {

    @Bean
    @org.springframework.boot.context.properties.ConfigurationProperties(prefix = "waliapi.security")
    public SecuritySettings securitySettings() {
        return SecuritySettings.builder()
                .enabled(true)
                .mode("audit")
                .scanUnicode(true)
                .scanTools(true)
                .scanNetwork(true)
                .scanResponse(true)
                .redactSecrets(true)
                .blockOnCritical(true)
                .build();
    }
}
