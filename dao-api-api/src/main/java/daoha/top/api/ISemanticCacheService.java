package daoha.top.api;

import java.util.List;
import java.util.Map;

/**
 * 语义缓存管理接口
 *
 * @author daohaha
 */
public interface ISemanticCacheService {

    /** 最近缓存列表 */
    List<Map<String, Object>> listRecent(int limit);

    /** 清空缓存 */
    boolean clear();

    /** 统计信息 */
    Map<String, Object> stats();
}
