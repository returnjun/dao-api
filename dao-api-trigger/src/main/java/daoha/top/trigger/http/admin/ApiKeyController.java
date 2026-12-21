package daoha.top.trigger.http.admin;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;
import daoha.top.api.IChannelService;
import daoha.top.api.dto.ApiKeyDTO;
import daoha.top.api.response.Response;
import daoha.top.domain.channel.service.IDispatcher;
import daoha.top.domain.gateway.model.valobj.ModelPrice;
import daoha.top.domain.gateway.service.billing.BillingService;
import daoha.top.types.enums.ResponseCode;

import java.math.BigDecimal;
import java.util.List;

/**
 * @author daohaha
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/api-keys")
public class ApiKeyController {

    private final IChannelService channelService;
    private final IDispatcher dispatcher;
    private final BillingService billing;

    public ApiKeyController(IChannelService channelService, IDispatcher dispatcher, BillingService billing) {
        this.channelService = channelService;
        this.dispatcher = dispatcher;
        this.billing = billing;
    }

    @GetMapping
    public Response<List<ApiKeyDTO>> list() {
        var keys = channelService.listApiKeys();
        for (ApiKeyDTO key : keys) {
            String secret = key.getKey();
            if (secret != null) {
                key.setKey("********" + (secret.length() > 8 ? secret.substring(secret.length() - 4) : ""));
            }
        }
        return Response.success(keys);
    }

    @GetMapping("/{id}")
    public Response<ApiKeyDTO> get(@PathVariable String id, jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return Response.<ApiKeyDTO>builder()
                .code("0000").info("成功")
                .data(channelService.getApiKey(id))
                .build();
    }

    @PostMapping
    public Response<ApiKeyDTO> create(@RequestBody ApiKeyDTO apiKey) {
        return Response.<ApiKeyDTO>builder()
                .code("0000").info("成功")
                .data(channelService.createApiKey(apiKey))
                .build();
    }

    @PutMapping
    public Response<Boolean> update(@RequestBody ApiKeyDTO apiKey) {
        return channelService.updateApiKey(apiKey)
                ? Response.success(true)
                : Response.fail(ResponseCode.ILLEGAL_PARAMETER, "密钥不存在");
    }

    @PutMapping("/{id}")
    public Response<Boolean> update(@PathVariable String id, @RequestBody ApiKeyDTO apiKey) {
        apiKey.setId(id);
        return update(apiKey);
    }

    @GetMapping("/model-prices")
    public Response<ModelPriceCatalog> modelPrices() {
        return Response.success(new ModelPriceCatalog(dispatcher.listModels(null),
                billing.listModelPrices().stream().map(ModelPriceDTO::from).toList()));
    }

    @PutMapping("/model-prices")
    public Response<ModelPriceDTO> saveModelPrice(@RequestBody ModelPriceDTO input) {
        ModelPrice price = new ModelPrice(input.model(), input.inputUsdPerMillion(), input.outputUsdPerMillion(),
                input.maxInputTokens(), input.maxOutputTokens());
        billing.saveModelPrice(price);
        return Response.success(ModelPriceDTO.from(price));
    }

    public record ModelPriceCatalog(List<String> models, List<ModelPriceDTO> prices) {}

    public record ModelPriceDTO(String model,
                                @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal inputUsdPerMillion,
                                @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal outputUsdPerMillion,
                                Integer maxInputTokens, Integer maxOutputTokens) {
        private static ModelPriceDTO from(ModelPrice price) {
            return new ModelPriceDTO(price.model(), price.inputUsdPerMillion(), price.outputUsdPerMillion(),
                    price.maxInputTokens(), price.maxOutputTokens());
        }
    }

    @DeleteMapping("/{id}")
    public Response<Boolean> delete(@PathVariable String id) {
        return Response.<Boolean>builder()
                .code("0000").info("成功")
                .data(channelService.deleteApiKey(id))
                .build();
    }
}
