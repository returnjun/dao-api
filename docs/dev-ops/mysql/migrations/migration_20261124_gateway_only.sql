-- DaoApi gateway-only cleanup. Back up existing data before execution.
-- Explicit migration; never executed automatically at application startup.
DROP TABLE IF EXISTS `agent_configs`;
DROP TABLE IF EXISTS `kb_chunks`;
DROP TABLE IF EXISTS `kb_conversations`;
DROP TABLE IF EXISTS `kb_documents`;
DROP TABLE IF EXISTS `kb_index_meta`;
DROP TABLE IF EXISTS `kb_sources`;
DROP TABLE IF EXISTS `kb_tasks`;
DROP TABLE IF EXISTS `kb_knowledge_bases`;
DROP TABLE IF EXISTS `wiki_graph_clusters`;
DROP TABLE IF EXISTS `wiki_graph_edges`;
DROP TABLE IF EXISTS `wiki_pages_fts`;
DROP TABLE IF EXISTS `wiki_pages`;
DROP TABLE IF EXISTS `wiki_sessions`;
DROP TABLE IF EXISTS `wiki_sources`;
DROP TABLE IF EXISTS `wiki_tasks`;
DROP TABLE IF EXISTS `wiki_projects`;
