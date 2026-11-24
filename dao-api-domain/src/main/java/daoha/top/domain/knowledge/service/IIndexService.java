package daoha.top.domain.knowledge.service;

import daoha.top.domain.knowledge.model.entity.SearchResultEntity;

import java.util.List;
import java.util.Map;

/**
 * @author daohaha
 */
public interface IIndexService {
    Map<String, Object> buildIndex(String kbId);
    Map<String, String> getIndexStatus(String kbId);
    Map<String, Object> dropIndex(String kbId);
    List<SearchResultEntity> searchWithIndex(String kbId, float[] queryVector, int topK);
}
