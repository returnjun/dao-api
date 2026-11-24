package daoha.top.domain.knowledge.service;

import daoha.top.domain.knowledge.model.entity.KbChunkEntity;
import daoha.top.domain.knowledge.model.valobj.ChunkConfigVO;
import daoha.top.domain.knowledge.model.valobj.ChunkMetadataVO;

import java.util.List;

/**
 * @author daohaha
 */
public interface ITextSplitter {
    List<KbChunkEntity> split(String content, String fileType, ChunkConfigVO config, ChunkMetadataVO metadata);
    List<KbChunkEntity> splitText(String content, ChunkConfigVO config, ChunkMetadataVO metadata);
    List<KbChunkEntity> splitMarkdown(String content, ChunkConfigVO config, ChunkMetadataVO metadata);
    int estimateTokens(String text);
}
