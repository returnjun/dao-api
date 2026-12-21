package daoha.top.trigger.auth;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/** 只信任容器运行时分配的连接对端。生产配置缺失时停止启动，禁止回落到开放模式。 */
@Component
public final class DeploymentAccess {
    private final boolean privateMode;
    private final Set<String> clients;
    private final String console;
    private final String gatewayBaseUrl;

    @Autowired
    public DeploymentAccess(Environment env) {
        this(env.acceptsProfiles(Profiles.of("prod")), env.getProperty("daoapi.private.clients", ""),
                env.getProperty("daoapi.private.console", ""), env.getProperty("daoapi.private.gateway-base-url", ""));
        if (!privateMode) return;
        if (!"none".equalsIgnoreCase(env.getProperty("server.forward-headers-strategy", "none"))) {
            throw new IllegalStateException("私有部署禁止将转发头作为连接来源");
        }
        for (String required : Set.of("spring.datasource.password", "daoapi.admin.password", "DAOAPI_CHANNEL_MASTER_KEY")) {
            if (env.getProperty(required, "").isBlank()) throw new IllegalStateException("缺少私有部署配置 " + required);
        }
    }

    DeploymentAccess(boolean production, String allowed, String admin, String address) {
        this.privateMode = production;
        if (!production) {
            clients = Set.of();
            console = "";
            gatewayBaseUrl = "";
            return;
        }
        clients = Arrays.stream(allowed.split(",", -1)).map(String::trim)
                .map(DeploymentAccess::privateIPv4).collect(Collectors.toUnmodifiableSet());
        console = privateIPv4(admin.trim());
        if (clients.contains(console)) throw new IllegalArgumentException("控制台地址不能同时用作业务容器地址");
        URI url = URI.create(address);
        if (url.getHost() == null || url.getUserInfo() != null || url.getQuery() != null || url.getFragment() != null
                || !Set.of("http", "https").contains(url.getScheme()) || !"/v1".equals(url.getPath())) {
            throw new IllegalArgumentException("容器接入地址应为完整的 /v1 地址");
        }
        gatewayBaseUrl = address;
    }

    private static String privateIPv4(String ip) {
        String[] parts = ip.split("\\.", -1);
        if (parts.length == 4 && Arrays.stream(parts).allMatch(
                p -> p.matches("0|[1-9][0-9]{0,2}") && Integer.parseInt(p) < 256)) {
            int second = Integer.parseInt(parts[1]);
            if (parts[0].equals("10") || (parts[0].equals("172") && second >= 16 && second <= 31)
                    || (parts[0].equals("192") && second == 168)) return ip;
        }
        throw new IllegalArgumentException("请配置明确的业务容器和管理代理私有 IPv4 地址");
    }

    public boolean privateMode() { return privateMode; }
    public String gatewayBaseUrl() { return gatewayBaseUrl; }
    public boolean isClient(String peer) { return clients.contains(peer); }

    public boolean permits(String peer, String path) {
        boolean local = "127.0.0.1".equals(peer) || "::1".equals(peer) || "0:0:0:0:0:0:0:1".equals(peer);
        if (!privateMode) return local;
        if (local) return "/health".equals(path);
        if (path.startsWith("/v1/")) return isClient(peer);
        if (!console.equals(peer)) return false;
        return !path.equals("/api/v1/auth/guest") && !path.startsWith("/api/v1/guest/")
                && !path.equals("/guest.html");
    }
}
