package io.github.broken_dog.notetone.config;

import org.jspecify.annotations.Nullable;

public record ResourcePackSettings(
        boolean required,
        String prompt,
        String publicUrl,
        String bindAddress,
        int port,
        String path,
        String advertisedHost,
        HttpMode httpMode
) {
    public enum HttpMode { AUTO, ENABLED, DISABLED }

    public ResourcePackSettings(boolean required, String prompt, String publicUrl, String bindAddress,
                                int port, String path, String advertisedHost) {
        this(required, prompt, publicUrl, bindAddress, port, path, advertisedHost, HttpMode.AUTO);
    }

    /** 结合服务端环境判断是否需要监听，不依赖实际启动结果。 */
    public boolean shouldStartHttp(String serverIp) {
        return switch (httpMode) {
            case ENABLED -> true;
            case DISABLED -> false;
            case AUTO -> publicUrl.isEmpty() && resolveAdvertisedHost(serverIp) != null;
        };
    }

    /**
     * 根据配置推导下载地址。显式 URL 优先；自动生成时使用实际绑定端口。
     *
     * @param serverIp 服务器 IP 地址，用于推断下载地址。
     * @param actualPort 实际绑定端口，用于生成下载地址。
     * @return 下载地址，配置中未指定且无法推断时返回 null。
     */
    @Nullable
    public String resolvePackUrl(String serverIp, int actualPort) {
        if (!publicUrl.isEmpty()) {
            return publicUrl;
        }
        if (httpMode == HttpMode.DISABLED || actualPort < 1 || actualPort > 65535) {
            return null;
        }
        String host = resolveAdvertisedHost(serverIp);
        return host == null ? null : buildUrl(host, actualPort, path);
    }

    /** 只有监听地址、端口和请求路径由 HTTP 实例持有。 */
    public boolean sameHttpBinding(ResourcePackSettings other) {
        return bindAddress.equals(other.bindAddress) && port == other.port && path.equals(other.path);
    }

    private String resolveAdvertisedHost(String serverIp) {
        String host = advertisedHost == null || advertisedHost.isBlank() ? serverIp : advertisedHost;
        if (host == null || host.isBlank()) {
            return null;
        }
        host = host.trim();
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        // 拒绝 IPv4 和 IPv6 的任意地址，包括带方括号和展开形式的 IPv6。
        if (host.isEmpty() || host.equals("0.0.0.0") || (host.contains(":") && host.matches("[0:]+"))) {
            return null;
        }
        return host;
    }

    private static String buildUrl(String host, int port, String path) {
        String hostPart = host.contains(":") ? "[" + host + "]" : host;
        return "http://" + hostPart + ":" + port + path;
    }
}
