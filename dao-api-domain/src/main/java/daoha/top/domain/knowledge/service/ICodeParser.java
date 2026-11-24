package daoha.top.domain.knowledge.service;

import daoha.top.domain.knowledge.service.parser.CodeParser.SymbolInfo;
import daoha.top.domain.knowledge.service.parser.CodeParser.SymbolChunk;

import java.util.List;

/**
 * @author daohaha
 */
public interface ICodeParser {
    List<SymbolInfo> parseSymbols(String code, String language);
    List<SymbolChunk> splitBySymbols(String code, String language, int maxChunkSize);
}
