package daoha.top.infrastructure.dao;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import daoha.top.infrastructure.dao.po.KbKnowledgeBasePO;

import java.util.List;

/**
 * @author daohaha
 */
@Mapper
public interface IKbKnowledgeBaseDao {

    /** 插入知识库 */
    int insert(KbKnowledgeBasePO po);

    /** 根据ID查询 */
    KbKnowledgeBasePO findById(@Param("id") String id);

    /** 查询全部 */
    List<KbKnowledgeBasePO> findAll();

    /** 更新知识库 */
    int update(KbKnowledgeBasePO po);

    /** 根据ID删除 */
    int deleteById(@Param("id") String id);

    /** 统计知识库的对话数量 */
    int countConversations(@Param("kbId") String kbId);
}
