package daoha.top.domain.knowledge.service;

import daoha.top.domain.knowledge.service.parser.DocumentParser;

/**
 * @author daohaha
 */
public interface IDocumentParser {
    DocumentParser.ParsedContent parseFile(String filename, byte[] content);
    DocumentParser.ParsedContent parseFile(String filename, String content);
}
