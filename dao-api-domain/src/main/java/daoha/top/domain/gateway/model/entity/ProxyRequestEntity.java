package daoha.top.domain.gateway.model.entity;

import daoha.top.domain.gateway.model.valobj.BillingQuote;
import daoha.top.domain.gateway.model.valobj.ChannelAttempt;
import daoha.top.domain.gateway.model.valobj.GatewayEndpoint;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import daoha.top.domain.gateway.model.valobj.ModelTestTypeVO;
import java.util.Map;
/**
 * @author daohaha
 */

@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class ProxyRequestEntity {
    private String model;
    private Object body;
    private GatewayEndpoint endpoint;
    private boolean stream;
    private String apiKey;        // caller's api key
    private String protocolType;  // "openai", "anthropic", "responses"
    private Map<String, String> headers;
    private ModelTestTypeVO modelTestType;
    private BillingQuote billingQuote;
    private String traceId;
    private String upstreamRequestId;
    @Builder.Default
    private List<ChannelAttempt> attempts = new ArrayList<>();
}
