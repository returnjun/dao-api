package daoha.top.domain.gateway.model.entity;

import daoha.top.domain.gateway.model.valobj.BillingQuote;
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
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProxyRequestEntity {
    private String model;
    private Object body;          // raw JSON body (already in OpenAI format)
    private boolean stream;
    private String apiKey;        // caller's api key
    private String protocolType;  // "openai", "anthropic", "responses"
    private Map<String, String> headers;
    private ModelTestTypeVO modelTestType;
    private BillingQuote billingQuote;
}
