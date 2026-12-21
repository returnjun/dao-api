package daoha.top.domain.channel.model.valobj;

/** 仅含可展示的目录失败原因。不传递可能包含密钥、请求地址或响应内容的原始异常及附加异常。 */
public final class ModelCatalogException extends RuntimeException {
    public ModelCatalogException(String safeMessage) {
        super(safeMessage, null, false, true);
    }
}
