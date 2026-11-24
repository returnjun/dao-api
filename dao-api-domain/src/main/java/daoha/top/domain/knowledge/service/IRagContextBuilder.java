package daoha.top.domain.knowledge.service;

import daoha.top.domain.knowledge.model.entity.SearchResultEntity;
import daoha.top.domain.knowledge.service.rag.RagService.ConversationMessage;

import java.util.List;

/**
 * @author daohaha
 */
public interface IRagContextBuilder {
    String buildContext(List<SearchResultEntity> results);
    String buildRagPrompt(String context, String query, List<ConversationMessage> history);
    String trimContext(String prompt, int contextLimit);
    int getModelContextLimit(String model);
}
