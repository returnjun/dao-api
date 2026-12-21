package daoha.top.domain.gateway.service.billing;

public class BillingException extends RuntimeException {
    private final int status;
    private final String type;

    public BillingException(int status, String type, String message) {
        super(message);
        this.status = status;
        this.type = type;
    }

    public int status() {
        return status;
    }

    public String type() {
        return type;
    }
}
