package daoha.top.domain.knowledge.service;

import daoha.top.domain.knowledge.model.entity.RagAnswerEntity;
import daoha.top.domain.knowledge.model.entity.SearchResultEntity;
import daoha.top.domain.knowledge.service.rag.RagService.ConversationMessage;

import java.util.List;

/**
 * @author daohaha
 */
public interface IRagService {
    RagAnswerEntity ask(String kbId, String query, String embeddingModel,
                        String chatModel, int topK, List<ConversationMessage> history);
    RagAnswerEntity askWithConfig(String kbId, String query, String embeddingModel,
                                   String chatModel, int topK, String searchMode,
                                   float vectorWeight, float keywordWeight,
                                   List<ConversationMessage> history);
    RagAnswerEntity deepResearch(String kbId, String query, String embeddingModel,
                                  String chatModel, int topK, int maxRounds);
    List<SearchResultEntity> searchByMode(String kbId, String query, int topK,
                                           String searchMode, String embeddingModel);
    @Deprecated
    List<SearchResultEntity> searchByMode(String kbId, String query, int topK, String searchMode);
}
