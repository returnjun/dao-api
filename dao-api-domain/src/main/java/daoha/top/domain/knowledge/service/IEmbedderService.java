package daoha.top.domain.knowledge.service;

import java.util.List;

/**
 * @author daohaha
 */
public interface IEmbedderService {
    List<float[]> embed(List<String> texts, String model);
    float[] embed(String text, String model);
}
