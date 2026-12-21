package daoha.top.domain.gateway.model.valobj;

/** Only these JSON endpoints may select an upstream path. Never append a client-supplied URL. */
public enum GatewayEndpoint {
    CHAT("/chat/completions"), RESPONSES("/responses"), MESSAGES("/messages"),
    COMPLETIONS("/completions"), EMBEDDINGS("/embeddings"), IMAGES("/images/generations"),
    MODERATIONS("/moderations");

    private final String suffix;

    GatewayEndpoint(String suffix) {
        this.suffix = suffix;
    }

    public String suffix() { return suffix; }

    public static GatewayEndpoint fromPath(String path) {
        for (var value : values()) {
            if (("/v1" + value.suffix).equals(path)) return value;
        }
        throw new IllegalArgumentException("Unsupported endpoint");
    }
}
