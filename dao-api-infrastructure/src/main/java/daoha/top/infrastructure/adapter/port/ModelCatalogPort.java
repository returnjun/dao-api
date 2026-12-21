package daoha.top.infrastructure.adapter.port;

import daoha.top.domain.channel.adapter.port.IModelCatalogPort;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.channel.model.valobj.ChannelTypeVO;
import daoha.top.domain.channel.model.valobj.ModelCatalogException;
import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** 仅访问模型目录。一次发现共用截止时间，不跟随重定向或上游返回的分页 URL。 */
@Component
public final class ModelCatalogPort implements IModelCatalogPort {
    @Value("${daoapi.catalog.allowed-origins:${DAOAPI_CATALOG_ALLOWED_ORIGINS:}}")
    private String allowedOrigins = "";

    private static final int MAX_PAGE_BYTES = 4 * 1024 * 1024;
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .followSslRedirects(false)
            .build();

    @Override
    public List<String> discover(ChannelEntity channel) {
        return fetch(channel, CLIENT).models();
    }

    @Override
    public Preview preview(ChannelEntity channel) {
        HttpUrl base = CatalogPreviewTarget.normalize(channel.getBaseUrl(), channel.getType(), channel.getApiKey());
        var client = CLIENT.newBuilder()
                .proxy(java.net.Proxy.NO_PROXY)
                .dns(CatalogPreviewTarget.resolver(base, channel.getType(), allowedOrigins)).build();
        var draft = ChannelEntity.builder().type(channel.getType()).apiKey(channel.getApiKey())
                .baseUrl(base.toString().replaceFirst("/+$", "")).build();
        return fetch(draft, client);
    }

    private Preview fetch(ChannelEntity channel, OkHttpClient client) {
        try {
            String effectiveBase = channel.getBaseUrl();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
            ModelCatalogReader reader = new ModelCatalogReader(channel.getType(), channel.getApiKey());
            Request request = request(channel, null);
            while (true) {
                Call call = client.newCall(request);
                call.timeout().deadlineNanoTime(deadline);
                try (Response response = call.execute()) {
                    if (response.code() != 200) {
                        Request alternate = alternateEndpoint(request, response.code());
                        if (alternate != null) {
                            request = alternate;
                            effectiveBase = channel.getBaseUrl().replaceFirst("/+$", "") + "/v1";
                            continue;
                        }
                        throw new ModelCatalogException("上游模型目录返回 HTTP " + response.code());
                    }
                    ResponseBody body = response.body();
                    if (body == null || body.contentLength() > MAX_PAGE_BYTES) {
                        throw new ModelCatalogException("上游模型目录为空或超出大小限制");
                    }
                    // 包括分块和压缩传输，按实际解压后的字节数限制读取。
                    byte[] bytes = body.byteStream().readNBytes(MAX_PAGE_BYTES + 1);
                    if (bytes.length > MAX_PAGE_BYTES) {
                        throw new ModelCatalogException("上游模型目录超出大小限制");
                    }
                    String cursor = reader.accept(response.headers(), bytes);
                    if (cursor == null) return new Preview(effectiveBase, reader.models());
                    request = request(channel, cursor);
                }
            }
        } catch (ModelCatalogException failure) {
            throw failure;
        } catch (javax.net.ssl.SSLException handshake) {
            throw new ModelCatalogException("上游 TLS 握手失败，请检查网络出口和证书");
        } catch (java.net.UnknownHostException dns) {
            throw new ModelCatalogException("无法解析上游域名");
        } catch (InterruptedIOException timeout) {
            throw new ModelCatalogException("上游模型目录请求超时或被中断");
        } catch (IOException failure) {
            throw new ModelCatalogException("无法读取上游模型目录");
        } catch (RuntimeException failure) {
            throw new ModelCatalogException("模型目录请求配置或响应异常");
        }
    }

    /** 兼容仅填主机名的渠道。仅当根目录没有 /models 时尝试同源的 /v1/models。 */
    static Request alternateEndpoint(Request request, int status) {
        if (status != 404 || request.header("Authorization") == null || !request.url().encodedPath().equals("/models")) {
            return null;
        }
        HttpUrl versioned = request.url().newBuilder().encodedPath("/v1/models").build();
        return request.newBuilder().url(versioned).build();
    }

    static Request request(ChannelEntity channel, String cursor) {
        ChannelTypeVO type = channel.getType();
        String key = channel.getApiKey();
        if (type != ChannelTypeVO.OLLAMA && (key == null || key.isBlank())) {
            throw new ModelCatalogException("缺少渠道密钥");
        }
        HttpUrl base = HttpUrl.get(channel.getBaseUrl().strip().replaceFirst("/+$", ""));
        if (!base.username().isEmpty() || !base.password().isEmpty() || base.query() != null || base.fragment() != null) {
            throw new ModelCatalogException("模型目录地址不能包含凭据、查询参数或片段");
        }
        HttpUrl.Builder url = base.newBuilder();
        Request.Builder request = new Request.Builder().get().header("Accept", "application/json");
        switch (type) {
            case CLAUDE -> {
                if (!base.encodedPath().endsWith("/v1")) url.addPathSegment("v1");
                url.addPathSegment("models").addQueryParameter("limit", "1000");
                if (cursor != null) url.addQueryParameter("after_id", cursor);
                request.header("x-api-key", key).header("anthropic-version", "2023-06-01");
            }
            case GEMINI -> {
                url.addPathSegment("models").addQueryParameter("pageSize", "1000");
                if (cursor != null) url.addQueryParameter("pageToken", cursor);
                request.header("x-goog-api-key", key);
            }
            case OLLAMA -> {
                // 对话使用 OpenAI 兼容的 /v1，已安装模型从同一服务的原生接口读取。
                if (base.encodedPath().endsWith("/v1")) url.removePathSegment(base.pathSize() - 1);
                if (!base.encodedPath().endsWith("/api")) url.addPathSegment("api");
                url.addPathSegment("tags");
            }
            default -> {
                url.addPathSegment("models");
                request.header("Authorization", "Bearer " + key);
                if (type == ChannelTypeVO.CUSTOM && channel.getConfig() != null
                        && channel.getConfig().get("headers") instanceof Map<?, ?> headers) {
                    customHeaders(request, headers);
                }
            }
        }
        return request.url(url.build()).build();
    }

    private static void customHeaders(Request.Builder request, Map<?, ?> headers) {
        Set<String> reserved = Set.of("host", "authorization", "proxy-authorization", "connection",
                "content-length", "transfer-encoding", "range", "x-http-method-override", "x-method-override");
        for (var entry : headers.entrySet()) {
            if (!(entry.getKey() instanceof String name) || !(entry.getValue() instanceof String value)
                    || reserved.contains(name.toLowerCase(Locale.ROOT))) {
                throw new ModelCatalogException("自定义渠道的请求头不适用于模型目录");
            }
            request.header(name, value);
        }
    }
}
