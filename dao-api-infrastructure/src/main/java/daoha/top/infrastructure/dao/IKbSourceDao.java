package daoha.top.infrastructure.dao;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import daoha.top.infrastructure.dao.po.KbSourcePO;

import java.util.List;

/**
 * @author daohaha
 */
@Mapper
public interface IKbSourceDao {

    /** 插入来源记录 */
    int insert(KbSourcePO po);

    /** 根据知识库ID查询来源列表 */
    List<KbSourcePO> findByKbId(@Param("kbId") String kbId);
}
