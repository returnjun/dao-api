package daoha.top.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.util.List;

import daoha.top.domain.channel.adapter.port.IChannelAdaptor;
import daoha.top.domain.channel.adapter.repository.IChannelRepository;
import daoha.top.domain.channel.service.IDispatcher;
import daoha.top.domain.channel.service.dispatcher.Dispatcher;
import daoha.top.domain.gateway.service.IGatewayService;
import daoha.top.domain.gateway.adapter.repository.IBillingRepository;
import daoha.top.domain.gateway.service.billing.BillingService;
import daoha.top.domain.gateway.service.proxy.ProxyService;
import daoha.top.domain.log.adapter.repository.ILogRepository;
import daoha.top.domain.log.service.record.LogService;
import daoha.top.domain.protocol.service.protocol.AnthropicConverter;
import daoha.top.domain.protocol.service.protocol.ProtocolDetector;
import daoha.top.domain.protocol.service.protocol.ResponsesConverter;
import daoha.top.domain.security.service.scanner.CredentialScanner;
import daoha.top.domain.security.service.scanner.NetworkScanner;
import daoha.top.domain.security.service.scanner.PathScanner;
import daoha.top.domain.security.service.scanner.SecurityScanner;
import daoha.top.domain.security.service.scanner.ToolRiskScanner;
import daoha.top.domain.security.service.scanner.TrackingScanner;
import daoha.top.domain.security.service.scanner.UnicodeScanner;
import daoha.top.domain.stats.adapter.repository.IStatsRepository;
import daoha.top.domain.stats.service.metrics.StatsService;

/**
 * 领域层 Bean 装配。
 * <p>
 * 领域服务保持技术中立（无 Spring 注解），由应用层统一装配，
 * 遵循 DDD「领域层不依赖基础设施框架」的规范。
 *
 * @author daohaha
 */
@Configuration
public class DomainConfiguration {





    @Bean
    public AnthropicConverter anthropicConverter() {
        return new AnthropicConverter();
    }



    @Bean
    public CredentialScanner credentialScanner() {
        return new CredentialScanner();
    }

    @Bean
    public Dispatcher dispatcher(IChannelRepository channelRepository) {
        return new Dispatcher(channelRepository);
    }



















    @Bean
    public LogService logService(ILogRepository logRepository) {
        return new LogService(logRepository);
    }



    @Bean
    public NetworkScanner networkScanner() {
        return new NetworkScanner();
    }



    @Bean
    public PathScanner pathScanner() {
        return new PathScanner();
    }

    @Bean
    public ProtocolDetector protocolDetector() {
        return new ProtocolDetector();
    }

    @Bean
    public BillingService billingService(IBillingRepository repository) {
        return new BillingService(repository);
    }

    @Bean
    public ProxyService proxyService(IDispatcher dispatcher, List<IChannelAdaptor> adaptors, BillingService billing) {
        return new ProxyService(dispatcher, adaptors, billing);
    }





    @Bean
    public ResponsesConverter responsesConverter() {
        return new ResponsesConverter();
    }





    @Bean
    public SecurityScanner securityScanner(CredentialScanner credentialScanner, PathScanner pathScanner, UnicodeScanner unicodeScanner, NetworkScanner networkScanner, ToolRiskScanner toolRiskScanner, TrackingScanner trackingScanner) {
        return new SecurityScanner(credentialScanner, pathScanner, unicodeScanner, networkScanner, toolRiskScanner, trackingScanner);
    }



    @Bean
    public StatsService statsService(IStatsRepository statsRepository) {
        return new StatsService(statsRepository);
    }



    @Bean
    public ToolRiskScanner toolRiskScanner() {
        return new ToolRiskScanner();
    }

    @Bean
    public TrackingScanner trackingScanner() {
        return new TrackingScanner();
    }

    @Bean
    public UnicodeScanner unicodeScanner() {
        return new UnicodeScanner();
    }















}
