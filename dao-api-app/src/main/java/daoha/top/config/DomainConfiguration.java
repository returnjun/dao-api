package daoha.top.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.util.List;

import daoha.top.domain.agent.adapter.repository.IAgentRepository;
import daoha.top.domain.agent.service.IAgentArmoryService;
import daoha.top.domain.agent.service.armory.AgentArmoryService;
import daoha.top.domain.agent.service.armory.factory.IAgentBuilder;
import daoha.top.domain.agent.service.armory.factory.LlmAgentBuilder;
import daoha.top.domain.agent.service.armory.factory.LoopAgentBuilder;
import daoha.top.domain.agent.service.armory.factory.ParallelAgentBuilder;
import daoha.top.domain.agent.service.armory.factory.SequentialAgentBuilder;
import daoha.top.domain.agent.service.chat.AgentChatService;
import daoha.top.domain.channel.adapter.port.IChannelAdaptor;
import daoha.top.domain.channel.adapter.repository.IChannelRepository;
import daoha.top.domain.channel.service.IDispatcher;
import daoha.top.domain.channel.service.dispatcher.Dispatcher;
import daoha.top.domain.gateway.service.IGatewayService;
import daoha.top.domain.gateway.service.proxy.ProxyService;
import daoha.top.domain.knowledge.adapter.port.IEmbedderPort;
import daoha.top.domain.knowledge.adapter.repository.IKbRepository;
import daoha.top.domain.knowledge.service.IEmbedderService;
import daoha.top.domain.knowledge.service.IRetrieverService;
import daoha.top.domain.knowledge.service.IIndexService;
import daoha.top.domain.knowledge.service.ITextSplitter;
import daoha.top.domain.knowledge.service.chunk.TextSplitter;
import daoha.top.domain.knowledge.service.embed.EmbedderPortService;
import daoha.top.domain.knowledge.service.importer.ImporterService;
import daoha.top.domain.knowledge.service.importer.strategy.GitImportStrategy;
import daoha.top.domain.knowledge.service.importer.strategy.ImportStrategy;
import daoha.top.domain.knowledge.service.importer.strategy.LocalDirImportStrategy;
import daoha.top.domain.knowledge.service.importer.strategy.UrlImportStrategy;
import daoha.top.domain.knowledge.service.index.IndexService;
import daoha.top.domain.knowledge.service.parser.CodeParser;
import daoha.top.domain.knowledge.service.parser.DocumentParser;
import daoha.top.domain.knowledge.service.rag.RagContextBuilder;
import daoha.top.domain.knowledge.service.rag.RagService;
import daoha.top.domain.knowledge.service.retrieve.RetrieverService;
import daoha.top.domain.knowledge.service.retrieve.strategy.HybridSearchStrategy;
import daoha.top.domain.knowledge.service.retrieve.strategy.KeywordSearchStrategy;
import daoha.top.domain.knowledge.service.retrieve.strategy.SearchStrategy;
import daoha.top.domain.knowledge.service.retrieve.strategy.SearchStrategyFactory;
import daoha.top.domain.knowledge.service.retrieve.strategy.VectorSearchStrategy;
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
import daoha.top.domain.wiki.adapter.port.IWikiLlmPort;
import daoha.top.domain.wiki.adapter.repository.IWikiRepository;
import daoha.top.domain.wiki.service.IWikiGraphService;
import daoha.top.domain.wiki.service.IWikiIngestService;
import daoha.top.domain.wiki.service.IWikiRagService;
import daoha.top.domain.wiki.service.IWikiSearchService;
import daoha.top.domain.wiki.service.graph.WikiGraphService;
import daoha.top.domain.wiki.service.ingest.WikiIngestService;
import daoha.top.domain.wiki.service.rag.WikiRagService;
import daoha.top.domain.wiki.service.search.WikiSearchService;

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
    public AgentArmoryService agentArmoryService(IAgentRepository agentRepository, List<IAgentBuilder> builders) {
        return new AgentArmoryService(agentRepository, builders);
    }

    @Bean
    public AgentChatService agentChatService(IAgentArmoryService armoryService, IAgentRepository agentRepository, IChannelRepository channelRepository, IGatewayService gatewayService) {
        return new AgentChatService(armoryService, agentRepository, channelRepository, gatewayService);
    }

    @Bean
    public AnthropicConverter anthropicConverter() {
        return new AnthropicConverter();
    }

    @Bean
    public CodeParser codeParser() {
        return new CodeParser();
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
    public DocumentParser documentParser() {
        return new DocumentParser();
    }

    @Bean
    public EmbedderPortService embedderService(IDispatcher dispatcher, IChannelRepository channelRepository) {
        return new EmbedderPortService(dispatcher, channelRepository);
    }

    @Bean
    public GitImportStrategy gitImportStrategy() {
        return new GitImportStrategy();
    }

    @Bean
    public HybridSearchStrategy hybridSearchStrategy(IRetrieverService retrieverService) {
        return new HybridSearchStrategy(retrieverService);
    }

    @Bean
    public ImporterService importerService(IKbRepository kbRepository, ITextSplitter textSplitter, IEmbedderService embedderService, List<ImportStrategy> strategies) {
        return new ImporterService(kbRepository, textSplitter, embedderService, strategies);
    }

    @Bean
    public IndexService indexService(IKbRepository kbRepository) {
        return new IndexService(kbRepository);
    }

    @Bean
    public KeywordSearchStrategy keywordSearchStrategy(IRetrieverService retrieverService) {
        return new KeywordSearchStrategy(retrieverService);
    }

    @Bean
    public LlmAgentBuilder llmAgentBuilder() {
        return new LlmAgentBuilder();
    }

    @Bean
    public LocalDirImportStrategy localDirImportStrategy() {
        return new LocalDirImportStrategy();
    }

    @Bean
    public LogService logService(ILogRepository logRepository) {
        return new LogService(logRepository);
    }

    @Bean
    public LoopAgentBuilder loopAgentBuilder() {
        return new LoopAgentBuilder();
    }

    @Bean
    public NetworkScanner networkScanner() {
        return new NetworkScanner();
    }

    @Bean
    public ParallelAgentBuilder parallelAgentBuilder() {
        return new ParallelAgentBuilder();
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
    public ProxyService proxyService(IDispatcher dispatcher, List<IChannelAdaptor> adaptors) {
        return new ProxyService(dispatcher, adaptors);
    }

    @Bean
    public RagContextBuilder ragContextBuilder() {
        return new RagContextBuilder();
    }

    @Bean
    public RagService ragService(IRetrieverService retrieverService, IEmbedderService embedderService, IGatewayService proxyService, RagContextBuilder contextBuilder, SearchStrategyFactory searchStrategyFactory) {
        return new RagService(retrieverService, embedderService, proxyService, contextBuilder, searchStrategyFactory);
    }

    @Bean
    public ResponsesConverter responsesConverter() {
        return new ResponsesConverter();
    }

    @Bean
    public RetrieverService retrieverService(IKbRepository kbRepository, IEmbedderPort embedder, IIndexService indexService) {
        return new RetrieverService(kbRepository, embedder, indexService);
    }

    @Bean
    public SearchStrategyFactory searchStrategyFactory(List<SearchStrategy> strategies) {
        return new SearchStrategyFactory(strategies);
    }

    @Bean
    public SecurityScanner securityScanner(CredentialScanner credentialScanner, PathScanner pathScanner, UnicodeScanner unicodeScanner, NetworkScanner networkScanner, ToolRiskScanner toolRiskScanner, TrackingScanner trackingScanner) {
        return new SecurityScanner(credentialScanner, pathScanner, unicodeScanner, networkScanner, toolRiskScanner, trackingScanner);
    }

    @Bean
    public SequentialAgentBuilder sequentialAgentBuilder() {
        return new SequentialAgentBuilder();
    }

    @Bean
    public StatsService statsService(IStatsRepository statsRepository) {
        return new StatsService(statsRepository);
    }

    @Bean
    public TextSplitter textSplitter() {
        return new TextSplitter();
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

    @Bean
    public UrlImportStrategy urlImportStrategy() {
        return new UrlImportStrategy();
    }

    @Bean
    public VectorSearchStrategy vectorSearchStrategy(IRetrieverService retrieverService) {
        return new VectorSearchStrategy(retrieverService);
    }

    // ==================== Wiki ====================

    @Bean
    public IWikiIngestService wikiIngestService(IWikiRepository wikiRepository, IWikiLlmPort wikiLlmService, IWikiGraphService wikiGraphService,
                                                IEmbedderPort embedder) {
        return new WikiIngestService(wikiRepository, wikiLlmService, wikiGraphService, embedder, "text-embedding-3-small");
    }

    @Bean
    public IWikiSearchService wikiSearchService(IWikiRepository wikiRepository, IEmbedderPort embedder) {
        return new WikiSearchService(wikiRepository, embedder);
    }

    @Bean
    public IWikiGraphService wikiGraphService(IWikiRepository wikiRepository) {
        return new WikiGraphService(wikiRepository);
    }

    @Bean
    public IWikiRagService wikiRagService(IWikiRepository wikiRepository, IWikiSearchService wikiSearchService, IWikiLlmPort wikiLlmService) {
        return new WikiRagService(wikiRepository, wikiSearchService, wikiLlmService);
    }

}