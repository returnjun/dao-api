package daoha.top.cases.mcp;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import daoha.top.api.IKbService;
import daoha.top.api.IWikiService;
import daoha.top.api.dto.*;

import java.util.*;

/**
 * MCP 工具服务 —— 对齐 Rust 版 29 个 MCP 工具（知识库 13 + Wiki 16）。
 * <p>
 * case 应用层：双职责——
 * 其一，{@link #listTools} 输出 MCP 协议 tools/list 结构（name/description/inputSchema），
 *    供客户端做工具发现；
 * 其二，{@link #callTool} 按工具名分发到具体处理方法，把 MCP {name, arguments}
 *    调用翻译为知识库/Wiki 服务调用，结果统一包装为 MCP text content 结构；
 *    工具内异常转换为 isError=true 结果体而非抛出（LLM 可读，协议层自洽）。
 *
 * @author daohaha
 */
@Slf4j
@Service
public class McpServiceCase {

    private final IKbService kbService;
    private final IWikiService wikiService;

    public McpServiceCase(IKbService kbService, IWikiService wikiService) {
        this.kbService = kbService;
        this.wikiService = wikiService;
    }

    /**
     * 列出所有可用工具（29 个）。
     * <p>
     * 工具注册表：以声明式列出每个工具的名称、描述与 JSON Schema 入参约束
     * （与 callTool 的分发分支一一对应，新增工具需同步维护两处）。
     */
    public Map<String, Object> listTools() {
        List<Map<String, Object>> tools = new ArrayList<>();

        // ==================== 知识库工具（13） ====================
        tools.add(tool("list_knowledge_bases", "List all available knowledge bases.",
                Map.of(), List.of()));
        tools.add(tool("get_knowledge_base", "Get details of a specific knowledge base.",
                prop("kb_id", "string", "The knowledge base ID"), List.of("kb_id")));
        tools.add(tool("search_knowledge_base", "Search a knowledge base for relevant chunks without generating an answer.",
                props(
                        prop("kb_id", "string", "The knowledge base ID"),
                        prop("query", "string", "The search query"),
                        prop("top_k", "integer", "Number of results (default 5)"),
                        prop("search_mode", "string", "keyword, vector, or hybrid (default keyword)")
                ), List.of("kb_id", "query")));
        tools.add(tool("ask_knowledge_base", "Ask a question to a knowledge base and get an AI-generated answer with sources.",
                props(
                        prop("kb_id", "string", "The knowledge base ID"),
                        prop("question", "string", "The question to ask"),
                        prop("top_k", "integer", "Chunks to retrieve (default 5)"),
                        prop("search_mode", "string", "keyword, vector, or hybrid (default hybrid)")
                ), List.of("kb_id", "question")));
        tools.add(tool("deep_research_knowledge_base", "Run a multi-round deep research against a knowledge base.",
                props(
                        prop("kb_id", "string", "The knowledge base ID"),
                        prop("question", "string", "The research question")
                ), List.of("kb_id", "question")));
        tools.add(tool("list_documents", "List all documents in a knowledge base.",
                prop("kb_id", "string", "The knowledge base ID"), List.of("kb_id")));
        tools.add(tool("get_document", "Get a document's details by ID.",
                props(
                        prop("kb_id", "string", "The knowledge base ID"),
                        prop("doc_id", "string", "The document ID")
                ), List.of("kb_id", "doc_id")));
        tools.add(tool("get_knowledge_base_stats", "Get statistics (docs, chunks, tokens) of a knowledge base.",
                prop("kb_id", "string", "The knowledge base ID"), List.of("kb_id")));
        tools.add(tool("get_knowledge_base_tags", "Get content-derived tags of a knowledge base.",
                props(
                        prop("kb_id", "string", "The knowledge base ID"),
                        prop("limit", "integer", "Max tags to return (default 20)")
                ), List.of("kb_id")));
        tools.add(tool("list_knowledge_base_sources", "List import sources (git/dir/url/upload) of a knowledge base.",
                prop("kb_id", "string", "The knowledge base ID"), List.of("kb_id")));
        tools.add(tool("get_knowledge_base_index_status", "Get vector index build status of a knowledge base.",
                prop("kb_id", "string", "The knowledge base ID"), List.of("kb_id")));
        tools.add(tool("get_knowledge_base_task", "Get the status of an import/indexing task.",
                props(
                        prop("kb_id", "string", "The knowledge base ID"),
                        prop("task_id", "string", "The task ID")
                ), List.of("kb_id", "task_id")));
        tools.add(tool("get_knowledge_base_conversations", "Get recent conversation history of a knowledge base QA session.",
                prop("kb_id", "string", "The knowledge base ID"), List.of("kb_id")));

        // ==================== Wiki 工具（16） ====================
        tools.add(tool("list_wiki_projects", "List all wiki projects.",
                Map.of(), List.of()));
        tools.add(tool("get_wiki_project", "Get details of a specific wiki project.",
                prop("project_id", "string", "The wiki project ID"), List.of("project_id")));
        tools.add(tool("list_wiki_pages", "List all pages of a wiki project.",
                prop("project_id", "string", "The wiki project ID"), List.of("project_id")));
        tools.add(tool("get_wiki_page", "Get a wiki page's full content by path.",
                props(
                        prop("project_id", "string", "The wiki project ID"),
                        prop("path", "string", "The page path")
                ), List.of("project_id", "path")));
        tools.add(tool("search_wiki", "Search wiki pages (keyword/vector/hybrid), returning matched snippets.",
                props(
                        prop("project_id", "string", "The wiki project ID"),
                        prop("query", "string", "The search query"),
                        prop("limit", "integer", "Max results (default 10)"),
                        prop("mode", "string", "keyword, vector, or hybrid (default hybrid)")
                ), List.of("project_id", "query")));
        tools.add(tool("ask_wiki", "Ask a question against the wiki and get an AI-generated answer with sources.",
                props(
                        prop("project_id", "string", "The wiki project ID"),
                        prop("question", "string", "The question to ask")
                ), List.of("project_id", "question")));
        tools.add(tool("get_wiki_graph", "Get the full knowledge graph (nodes and edges) of a wiki project.",
                prop("project_id", "string", "The wiki project ID"), List.of("project_id")));
        tools.add(tool("get_wiki_subgraph", "Get a subgraph centered on a page within N hops.",
                props(
                        prop("project_id", "string", "The wiki project ID"),
                        prop("path", "string", "The center page path"),
                        prop("depth", "integer", "Hops (default 2)")
                ), List.of("project_id", "path")));
        tools.add(tool("get_wiki_graph_stats", "Get graph statistics (nodes, edges, clusters).",
                prop("project_id", "string", "The wiki project ID"), List.of("project_id")));
        tools.add(tool("get_wiki_graph_insights", "Get graph insights: serendipitous connections, knowledge gaps, communities, hub pages.",
                prop("project_id", "string", "The wiki project ID"), List.of("project_id")));
        tools.add(tool("rebuild_wiki_graph", "Rebuild the wiki knowledge graph from all pages.",
                prop("project_id", "string", "The wiki project ID"), List.of("project_id")));
        tools.add(tool("get_wiki_tags", "Get tags of a wiki project.",
                props(
                        prop("project_id", "string", "The wiki project ID"),
                        prop("limit", "integer", "Max tags (default 20)")
                ), List.of("project_id")));
        tools.add(tool("get_wiki_stats", "Get overall statistics of a wiki project.",
                prop("project_id", "string", "The wiki project ID"), List.of("project_id")));
        tools.add(tool("list_wiki_sources", "List ingest sources of a wiki project.",
                prop("project_id", "string", "The wiki project ID"), List.of("project_id")));
        tools.add(tool("get_wiki_queue_status", "Get the ingest queue status of a wiki project.",
                prop("project_id", "string", "The wiki project ID"), List.of("project_id")));
        tools.add(tool("list_wiki_tasks", "List recent ingest tasks of a wiki project.",
                prop("project_id", "string", "The wiki project ID"), List.of("project_id")));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("tools", tools);
        return result;
    }

    /**
     * 调用工具：按工具名分发到对应处理方法（知识库 13 + Wiki 16）。
     * 未知名返回 isError 结果；处理方法抛出的异常统一兜底为 isError 结果体。
     */
    public Map<String, Object> callTool(String toolName, Map<String, Object> arguments) {
        try {
            return switch (toolName) {
                // Knowledge Base
                case "ask_knowledge_base" -> kbAsk(arguments);
                case "search_knowledge_base" -> kbSearch(arguments);
                case "list_knowledge_bases" -> kbList();
                case "get_knowledge_base" -> kbGet(arguments);
                case "deep_research_knowledge_base" -> kbDeepResearch(arguments);
                case "list_documents" -> kbListDocs(arguments);
                case "get_document" -> kbGetDoc(arguments);
                case "get_knowledge_base_stats" -> kbStats(arguments);
                case "get_knowledge_base_tags" -> kbTags(arguments);
                case "list_knowledge_base_sources" -> kbSources(arguments);
                case "get_knowledge_base_index_status" -> kbIndexStatus(arguments);
                case "get_knowledge_base_task" -> kbTask(arguments);
                case "get_knowledge_base_conversations" -> kbConversations(arguments);
                // Wiki
                case "list_wiki_projects" -> wikiListProjects();
                case "get_wiki_project" -> wikiGetProject(arguments);
                case "list_wiki_pages" -> wikiListPages(arguments);
                case "get_wiki_page" -> wikiGetPage(arguments);
                case "search_wiki" -> wikiSearch(arguments);
                case "ask_wiki" -> wikiAsk(arguments);
                case "get_wiki_graph" -> wikiGraph(arguments);
                case "get_wiki_subgraph" -> wikiSubGraph(arguments);
                case "get_wiki_graph_stats" -> wikiGraphStats(arguments);
                case "get_wiki_graph_insights" -> wikiGraphInsights(arguments);
                case "rebuild_wiki_graph" -> wikiRebuildGraph(arguments);
                case "get_wiki_tags" -> wikiTags(arguments);
                case "get_wiki_stats" -> wikiStats(arguments);
                case "list_wiki_sources" -> wikiSources(arguments);
                case "get_wiki_queue_status" -> wikiQueueStatus(arguments);
                case "list_wiki_tasks" -> wikiTasks(arguments);
                default -> errorResult("Unknown tool: " + toolName);
            };
        } catch (Exception e) {
            log.error("MCP 工具调用失败: {} -> {}", toolName, e.getMessage(), e);
            return errorResult(e.getMessage());
        }
    }

    // ==================== 知识库工具实现 ====================

    /** ask_knowledge_base：向知识库提问，返回 AI 生成答案与引用来源。 */
    private Map<String, Object> kbAsk(Map<String, Object> args) {
        String kbId = require(args, "kb_id");
        String question = require(args, "question");
        KbAskRequestDTO request = new KbAskRequestDTO();
        request.setKbId(kbId);
        request.setQuestion(question);
        request.setTopK(intArg(args, "top_k", 5));
        request.setSearchMode(strArg(args, "search_mode", "hybrid"));
        KbAskResponseDTO answer = kbService.ask(kbId, request);
        return textResult(answer.getAnswer() != null ? answer.getAnswer() : "No answer generated",
                Map.of("sources", answer.getSources() != null ? answer.getSources() : List.of()));
    }

    /** search_knowledge_base：在知识库内检索相关 chunk（不生成答案），按相似度评分返回。 */
    private Map<String, Object> kbSearch(Map<String, Object> args) {
        String kbId = require(args, "kb_id");
        String query = require(args, "query");
        KbSearchRequestDTO request = new KbSearchRequestDTO();
        request.setQuery(query);
        request.setTopK(intArg(args, "top_k", 5));
        request.setSearchMode(strArg(args, "search_mode", "keyword"));
        List<KbSearchResultDTO> results = kbService.searchKb(kbId, request);
        List<Map<String, Object>> items = new ArrayList<>();
        for (KbSearchResultDTO r : results) {
            items.add(textItem(String.format("[Score: %.2f] %s", r.getScore(), r.getContent())));
        }
        return textResult("Found " + results.size() + " chunk(s)", Map.of("resultCount", results.size(), "content", items));
    }

    /** list_knowledge_bases：列出全部可用知识库（含索引状态）。 */
    private Map<String, Object> kbList() {
        List<KbKnowledgeBaseDTO> kbs = kbService.listKbs();
        List<Map<String, Object>> list = new ArrayList<>();
        for (KbKnowledgeBaseDTO kb : kbs) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", kb.getId());
            item.put("name", kb.getName());
            item.put("description", kb.getDescription());
            item.put("indexStatus", kb.getIndexStatus());
            list.add(item);
        }
        return textResult("Found " + kbs.size() + " knowledge base(s)", Map.of("knowledgeBases", list));
    }

    /** get_knowledge_base：按 id 查询单个知识库详情。 */
    private Map<String, Object> kbGet(Map<String, Object> args) {
        KbKnowledgeBaseDTO kb = kbService.getKb(require(args, "kb_id"));
        return textResult(kb != null ? kb.getName() : "Not found", Map.of("knowledgeBase", kb != null ? kb : Map.of()));
    }

    /** deep_research_knowledge_base：多轮深度研究（默认 top_k=8，检索更充分）。 */
    private Map<String, Object> kbDeepResearch(Map<String, Object> args) {
        String kbId = require(args, "kb_id");
        KbAskRequestDTO request = new KbAskRequestDTO();
        request.setKbId(kbId);
        request.setQuestion(require(args, "question"));
        request.setTopK(intArg(args, "top_k", 8));
        KbAskResponseDTO answer = kbService.deepResearch(kbId, request);
        return textResult(answer.getAnswer() != null ? answer.getAnswer() : "No answer generated",
                Map.of("sources", answer.getSources() != null ? answer.getSources() : List.of()));
    }

    /** list_documents：列出知识库内全部文档（含处理状态与 chunk 数）。 */
    private Map<String, Object> kbListDocs(Map<String, Object> args) {
        List<KbDocumentDTO> docs = kbService.listDocs(require(args, "kb_id"));
        List<Map<String, Object>> list = new ArrayList<>();
        for (KbDocumentDTO doc : docs) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", doc.getId());
            item.put("name", doc.getName());
            item.put("status", doc.getStatus());
            item.put("chunkCount", doc.getChunkCount());
            list.add(item);
        }
        return textResult("Found " + docs.size() + " document(s)", Map.of("documents", list));
    }

    /** get_document：按 id 查询单个文档详情。 */
    private Map<String, Object> kbGetDoc(Map<String, Object> args) {
        KbDocumentDTO doc = kbService.getDoc(require(args, "kb_id"), require(args, "doc_id"));
        return textResult(doc != null ? String.valueOf(doc.getName()) : "Not found",
                Map.of("document", doc != null ? doc : Map.of()));
    }

    /** get_knowledge_base_stats：查询知识库统计（文档数、chunk 数、Token 数）。 */
    private Map<String, Object> kbStats(Map<String, Object> args) {
        return textResult("Knowledge base stats retrieved", Map.of("stats", kbService.getKbStats(require(args, "kb_id"))));
    }

    /** get_knowledge_base_tags：获取内容自动衍生的标签（limit 缺省 20）。 */
    private Map<String, Object> kbTags(Map<String, Object> args) {
        List<KbTagDTO> tags = kbService.getTags(require(args, "kb_id"), intArg(args, "limit", 20));
        return textResult("Found " + tags.size() + " tag(s)", Map.of("tags", tags));
    }

    /** list_knowledge_base_sources：列出导入来源（git/dir/url/upload）。 */
    private Map<String, Object> kbSources(Map<String, Object> args) {
        return textResult("Sources retrieved", Map.of("sources", kbService.listSources(require(args, "kb_id"))));
    }

    /** get_knowledge_base_index_status：查询向量索引构建状态。 */
    private Map<String, Object> kbIndexStatus(Map<String, Object> args) {
        return textResult("Index status retrieved", Map.of("indexStatus", kbService.getIndexStatus(require(args, "kb_id"))));
    }

    /** get_knowledge_base_task：查询指定导入/索引任务的执行状态。 */
    private Map<String, Object> kbTask(Map<String, Object> args) {
        return textResult("Task status retrieved",
                Map.of("task", kbService.getTask(require(args, "kb_id"), require(args, "task_id"))));
    }

    /** get_knowledge_base_conversations：获取知识库问答会话的近期对话历史。 */
    private Map<String, Object> kbConversations(Map<String, Object> args) {
        return textResult("Conversations retrieved",
                Map.of("conversations", kbService.getConversations(require(args, "kb_id"))));
    }

    // ==================== Wiki 工具实现 ====================

    /** list_wiki_projects：列出全部 Wiki 项目（含页数统计）。 */
    private Map<String, Object> wikiListProjects() {
        List<WikiProjectDTO> projects = wikiService.listProjects();
        List<Map<String, Object>> list = new ArrayList<>();
        for (WikiProjectDTO p : projects) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", p.getId());
            item.put("name", p.getName());
            item.put("description", p.getDescription());
            item.put("pageCount", p.getPageCount());
            list.add(item);
        }
        return textResult("Found " + projects.size() + " wiki project(s)", Map.of("projects", list));
    }

    /** get_wiki_project：按 id 查询单个 Wiki 项目详情。 */
    private Map<String, Object> wikiGetProject(Map<String, Object> args) {
        WikiProjectDTO p = wikiService.getProject(require(args, "project_id"));
        return textResult(p != null ? p.getName() : "Not found", Map.of("project", p != null ? p : Map.of()));
    }

    /** list_wiki_pages：列出项目内全部页面（路径、标题、类型、Token 数）。 */
    private Map<String, Object> wikiListPages(Map<String, Object> args) {
        List<WikiPageDTO> pages = wikiService.listPages(require(args, "project_id"));
        List<Map<String, Object>> list = new ArrayList<>();
        for (WikiPageDTO page : pages) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("path", page.getPath());
            item.put("title", page.getTitle());
            item.put("pageType", page.getPageType());
            item.put("tokenCount", page.getTokenCount());
            list.add(item);
        }
        return textResult("Found " + pages.size() + " page(s)", Map.of("pages", list));
    }

    /** get_wiki_page：按路径读取页面全文；页面不存在返回 isError 结果。 */
    private Map<String, Object> wikiGetPage(Map<String, Object> args) {
        WikiPageDTO page = wikiService.getPage(require(args, "project_id"), require(args, "path"));
        if (page == null) return errorResult("Page not found: " + args.get("path"));
        return textResult(page.getContent() != null ? page.getContent() : "",
                Map.of("title", page.getTitle() != null ? page.getTitle() : "", "path", page.getPath()));
    }

    /** search_wiki：关键词/向量/混合检索页面，返回带路径与评分的命中片段。 */
    private Map<String, Object> wikiSearch(Map<String, Object> args) {
        List<WikiSearchResultDTO> results = wikiService.search(require(args, "project_id"), require(args, "query"),
                intArg(args, "limit", 10), strArg(args, "mode", "hybrid"));
        List<Map<String, Object>> items = new ArrayList<>();
        for (WikiSearchResultDTO r : results) {
            items.add(textItem(String.format("[%s | Score: %.2f] %s", r.getPath(), r.getScore() == null ? 0 : r.getScore(),
                    r.getSnippet() != null ? r.getSnippet() : r.getTitle())));
        }
        return textResult("Found " + results.size() + " result(s)", Map.of("resultCount", results.size(), "content", items));
    }

    /** ask_wiki：针对 Wiki 提问，返回 AI 生成答案与引用来源。 */
    private Map<String, Object> wikiAsk(Map<String, Object> args) {
        WikiAskRequestDTO request = new WikiAskRequestDTO();
        request.setQuestion(require(args, "question"));
        WikiAskResponseDTO answer = wikiService.ask(require(args, "project_id"), request);
        return textResult(answer.getAnswer() != null ? answer.getAnswer() : "No answer generated",
                Map.of("sources", answer.getSources() != null ? answer.getSources() : List.of()));
    }

    /** get_wiki_graph：获取项目完整知识图谱（节点与边全量）。 */
    private Map<String, Object> wikiGraph(Map<String, Object> args) {
        WikiGraphDataDTO graph = wikiService.getGraph(require(args, "project_id"));
        int nodes = graph != null && graph.getNodes() != null ? graph.getNodes().size() : 0;
        int edges = graph != null && graph.getEdges() != null ? graph.getEdges().size() : 0;
        return textResult(String.format("Graph has %d node(s) and %d edge(s)", nodes, edges),
                Map.of("graph", graph != null ? graph : Map.of()));
    }

    /** get_wiki_subgraph：以指定页面为中心取 N 跳子图（depth 缺省 2）。 */
    private Map<String, Object> wikiSubGraph(Map<String, Object> args) {
        WikiGraphDataDTO graph = wikiService.getSubGraph(require(args, "project_id"), require(args, "path"),
                intArg(args, "depth", 2));
        int nodes = graph != null && graph.getNodes() != null ? graph.getNodes().size() : 0;
        int edges = graph != null && graph.getEdges() != null ? graph.getEdges().size() : 0;
        return textResult(String.format("Subgraph has %d node(s) and %d edge(s)", nodes, edges),
                Map.of("graph", graph != null ? graph : Map.of()));
    }

    /** get_wiki_graph_stats：图谱统计（节点数、边数、聚类）。 */
    private Map<String, Object> wikiGraphStats(Map<String, Object> args) {
        return textResult("Graph stats retrieved", Map.of("stats", wikiService.getGraphStats(require(args, "project_id"))));
    }

    /** get_wiki_graph_insights：图谱洞察（偶发关联、知识盲区、社区、枢纽页）。 */
    private Map<String, Object> wikiGraphInsights(Map<String, Object> args) {
        return textResult("Graph insights retrieved", Map.of("insights", wikiService.getGraphInsights(require(args, "project_id"))));
    }

    /** rebuild_wiki_graph：触发全量重建知识图谱（异步任务，返回触发结果）。 */
    private Map<String, Object> wikiRebuildGraph(Map<String, Object> args) {
        return textResult("Graph rebuild triggered", Map.of("result", wikiService.rebuildGraph(require(args, "project_id"))));
    }

    /** get_wiki_tags：获取项目标签（limit 缺省 20）。 */
    private Map<String, Object> wikiTags(Map<String, Object> args) {
        List<WikiTagDTO> tags = wikiService.getTags(require(args, "project_id"), intArg(args, "limit", 20));
        return textResult("Found " + tags.size() + " tag(s)", Map.of("tags", tags));
    }

    /** get_wiki_stats：项目整体统计。 */
    private Map<String, Object> wikiStats(Map<String, Object> args) {
        return textResult("Wiki stats retrieved", Map.of("stats", wikiService.getStats(require(args, "project_id"))));
    }

    /** list_wiki_sources：列出项目的内容摄入来源。 */
    private Map<String, Object> wikiSources(Map<String, Object> args) {
        return textResult("Sources retrieved", Map.of("sources", wikiService.listSources(require(args, "project_id"))));
    }

    /** get_wiki_queue_status：查询项目摄入队列状态。 */
    private Map<String, Object> wikiQueueStatus(Map<String, Object> args) {
        return textResult("Queue status retrieved", Map.of("queue", wikiService.getQueueStatus(require(args, "project_id"))));
    }

    /** list_wiki_tasks：列出项目最近的摄入任务。 */
    private Map<String, Object> wikiTasks(Map<String, Object> args) {
        return textResult("Tasks retrieved", Map.of("tasks", wikiService.listTasks(require(args, "project_id"))));
    }

    // ==================== 辅助方法 ====================

    /** 必填参数提取：缺失或空值抛 IllegalArgumentException（由 callTool 统一转为 isError 结果）。 */
    private String require(Map<String, Object> args, String key) {
        Object val = args.get(key);
        if (val == null || val.toString().isEmpty()) {
            throw new IllegalArgumentException("Missing required argument: " + key);
        }
        return val.toString();
    }

    /** 可选整型参数提取，缺省取 def。 */
    private int intArg(Map<String, Object> args, String key, int def) {
        return args.get(key) instanceof Number n ? n.intValue() : def;
    }

    /** 可选字符串参数提取，缺省取 def。 */
    private String strArg(Map<String, Object> args, String key, String def) {
        Object val = args.get(key);
        return val != null && !val.toString().isEmpty() ? val.toString() : def;
    }

    /** 构造 MCP text content 单条内容项（{type:"text", text:...}）。 */
    private Map<String, Object> textItem(String text) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", "text");
        item.put("text", text);
        return item;
    }

    /** 构造成功结果：首条 text content 为摘要文本，extra 中的结构化数据平铺进结果体。 */
    private Map<String, Object> textResult(String text, Map<String, Object> extra) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("content", List.of(textItem(text)));
        result.putAll(extra);
        return result;
    }

    /** 构造单个工具的 tools/list 条目：name/description + JSON Schema 入参约束（properties/required）。 */
    private Map<String, Object> tool(String name, String description, Map<String, Object> properties, List<String> required) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", required);
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("name", name);
        t.put("description", description);
        t.put("inputSchema", schema);
        return t;
    }

    /** props(prop(...), prop(...)) 的便捷包装 */
    private Map<String, Object> props(Map<String, Object>... propMaps) {
        Map<String, Object> all = new LinkedHashMap<>();
        for (Map<String, Object> p : propMaps) {
            all.putAll(p);
        }
        return all;
    }

    /** 构造单个属性定义：{name: {type, description}}，供 props 合并进 inputSchema。 */
    private Map<String, Object> prop(String name, String type, String description) {
        Map<String, Object> p = new LinkedHashMap<>();
        Map<String, Object> def = new LinkedHashMap<>();
        def.put("type", type);
        def.put("description", description);
        p.put(name, def);
        return p;
    }

    /** 构造 isError=true 的错误结果体（未知名/参数缺失/执行异常的统一出口，LLM 可读）。 */
    private Map<String, Object> errorResult(String message) {
        return Map.of("content", List.of(Map.of(
                "type", "text",
                "text", "Error: " + message
        )), "isError", true);
    }
}
