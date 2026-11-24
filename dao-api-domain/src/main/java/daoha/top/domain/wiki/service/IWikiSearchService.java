package daoha.top.domain.wiki.service;

import daoha.top.domain.wiki.model.entity.WikiSearchResultEntity;

import java.util.List;

/**
 * Wiki 搜索服务接口
 * @author daohaha
 */
public interface IWikiSearchService {

    /**
     * 在项目页面中搜索
     *
     * @param projectId 项目ID
     * @param query     搜索关键词
     * @param limit     返回条数
     * @return 搜索结果列表
     */
    List<WikiSearchResultEntity> search(String projectId, String query, int limit);
}
