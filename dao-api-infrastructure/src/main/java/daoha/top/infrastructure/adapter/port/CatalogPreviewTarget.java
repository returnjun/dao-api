package daoha.top.infrastructure.adapter.port;

import daoha.top.domain.channel.model.valobj.ChannelTypeVO;
import daoha.top.domain.channel.model.valobj.ModelCatalogException;
import okhttp3.Dns;
import okhttp3.HttpUrl;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.List;

/** 尚未保存的目录只允许 HTTPS 公网或显式配置的本地服务。校验 OkHttp 实际使用的每个解析地址。 */
final class CatalogPreviewTarget {
    private CatalogPreviewTarget() {}

    static HttpUrl normalize(String input, ChannelTypeVO type, String key) {
        try {
            URI parsed = URI.create(input);
            if (parsed.getHost() == null || parsed.getRawUserInfo() != null || parsed.getRawQuery() != null
                    || parsed.getRawFragment() != null || !parsed.normalize().equals(parsed)
                    || (key != null && key.length() >= 8 && input.contains(key))) throw invalid();
            HttpUrl base = HttpUrl.get(input.replaceFirst("/+$", ""));
            if (base.encodedPath().equals("/")) {
                if (type == ChannelTypeVO.OPENAI && base.host().equals("api.openai.com")
                        || type == ChannelTypeVO.OLLAMA) return base.newBuilder().addPathSegment("v1").build();
                if (type == ChannelTypeVO.GEMINI && base.host().equals("generativelanguage.googleapis.com")) {
                    return base.newBuilder().addPathSegment("v1beta").build();
                }
            }
            return base;
        } catch (IllegalArgumentException invalidUrl) {
            throw invalid();
        }
    }

    static Dns resolver(HttpUrl base, ChannelTypeVO type, String allowedOrigins) {
        boolean localOllama = type == ChannelTypeVO.OLLAMA && base.port() == 11434
                && List.of("localhost", "127.0.0.1", "::1").contains(base.host());
        boolean allowed = Arrays.stream(allowedOrigins.split(",")).map(String::strip)
                .filter(value -> !value.isEmpty()).map(HttpUrl::parse)
                .anyMatch(url -> url != null && url.encodedPath().equals("/") && url.scheme().equals(base.scheme())
                        && url.host().equals(base.host()) && url.port() == base.port());
        if (!base.isHttps() && !allowed && !localOllama) {
            throw new ModelCatalogException("远程渠道请使用 HTTPS，内网服务需在网关配置允许的来源");
        }
        // 部分 HTTP 客户端对 IP 字面量跳过 DNS，提前执行相同的判断。
        if (base.host().contains(":") || base.host().matches("[0-9.]+")) {
            try {
                if (!permitted(InetAddress.getByName(base.host()), allowed || localOllama)) {
                    throw new ModelCatalogException("目录地址不允许访问，请核对内网来源配置");
                }
            } catch (UnknownHostException invalid) {
                throw invalid();
            }
        }
        return hostname -> {
            if (!hostname.equalsIgnoreCase(base.host())) throw new UnknownHostException();
            List<InetAddress> addresses = Dns.SYSTEM.lookup(hostname);
            for (var address : addresses) {
                if (localOllama && !allowed && !address.isLoopbackAddress() || !permitted(address, allowed || localOllama)) {
                    throw new ModelCatalogException("目录地址不允许访问，请核对内网来源配置");
                }
            }
            return addresses;
        };
    }

    static boolean permitted(InetAddress address, boolean local) {
        if (address.isLinkLocalAddress() || address.isAnyLocalAddress() || address.isMulticastAddress()) return false;
        byte[] ip = address.getAddress();
        if (ip.length == 4) {
            int a = ip[0] & 255, b = ip[1] & 255;
            if (a == 0 || a >= 240 || a == 100 && b >= 64 && b <= 127
                    || address.getHostAddress().equals("168.63.129.16")) return false;
        } else if ((ip[0] & 0xfe) == 0xfc) {
            return local;
        } else if ((ip[0] & 0xe0) != 0x20 && !address.isLoopbackAddress()) {
            return false;
        }
        return local || !(address.isSiteLocalAddress() || address.isLoopbackAddress());
    }

    private static ModelCatalogException invalid() {
        return new ModelCatalogException("请输入有效的 API 根地址，不要包含凭据、查询参数或片段");
    }
}
