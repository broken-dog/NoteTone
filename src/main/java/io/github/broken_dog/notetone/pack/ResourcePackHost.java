package io.github.broken_dog.notetone.pack;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.broken_dog.notetone.config.ResourcePackSettings;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;

/** 内置轻量 HTTP 服务 */
public final class ResourcePackHost {

    private static final String WILDCARD_IPV4 = "0.0.0.0";
    private static final String WILDCARD_IPV6 = "::";
    private static final String WILDCARD_IPV6_LONG = "0:0:0:0:0:0:0:0";

    private final ResourcePackSettings settings;
    private final String serverIp;
    private final Path zipFile;
    private final Logger logger;

    private HttpServer server;
    private String packUrl;

    public ResourcePackHost(ResourcePackSettings settings, String serverIp, Path zipFile, Logger logger) {
        this.settings = settings;
        this.serverIp = serverIp;
        this.zipFile = zipFile;
        this.logger = logger;
    }

    public String packUrl() {
        return packUrl;
    }

    public boolean isHttpRunning() {
        return server != null;
    }

    boolean shouldStartHttp() {
        return settings.shouldStartHttp()
                && (settings.httpMode() == ResourcePackSettings.HttpMode.ENABLED || resolveAdvertisedHost() != null);
    }

    public void start() {
        if (isHttpRunning()) {
            return;
        }
        String publicUrl = settings.publicUrl();
        if (!settings.shouldStartHttp()) {
            if (publicUrl.isEmpty()) {
                logger.info("内置 HTTP 已关闭且没有可用的公开地址，跳过资源包下发");
            } else {
                packUrl = publicUrl;
                logger.info("使用配置的公开地址下发资源包");
            }
            return;
        }

        String advertisedHost = publicUrl.isEmpty() ? resolveAdvertisedHost() : null;
        if (publicUrl.isEmpty() && advertisedHost == null) {
            logger.warning("无法确定客户端可访问的资源包地址，请配置 resource-pack.public-url 或 resource-pack.advertised-host"
                    + "（或服务端 server-ip）；本次不启用资源包下发");
            if (!shouldStartHttp()) {
                return;
            }
        }

        try {
            HttpServer httpServer = HttpServer.create(new InetSocketAddress(settings.bindAddress(), settings.port()), 0);
            httpServer.createContext("/", this::handleRequest);
            httpServer.start();
            server = httpServer;
        } catch (IOException | RuntimeException e) {
            logger.severe("无法启动内置资源包 HTTP 服务（" + settings.bindAddress() + ":" + settings.port()
                    + "）：" + e.getMessage());
            return;
        }

        int port = server.getAddress().getPort();
        if (!publicUrl.isEmpty()) {
            packUrl = publicUrl;
        } else if (advertisedHost != null) {
            packUrl = buildUrl(advertisedHost, port, settings.path());
        }
        logger.info("内置资源包 HTTP 服务已启动: " + server.getAddress() + settings.path());
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        packUrl = null;
    }

    private String resolveAdvertisedHost() {
        String host = settings.advertisedHost();
        if (host == null || host.isBlank()) {
            host = serverIp;
        }
        if (host == null) {
            return null;
        }
        host = host.trim();
        if (host.isEmpty() || host.equals(WILDCARD_IPV4) || host.equals(WILDCARD_IPV6)
                || host.equals(WILDCARD_IPV6_LONG)) {
            return null;
        }
        return host;
    }

    private static String buildUrl(String host, int port, String path) {
        // IPv6 字面量需要加方括号
        String hostPart = host.contains(":") && !host.startsWith("[") ? "[" + host + "]" : host;
        return "http://" + hostPart + ":" + port + path;
    }

    private void handleRequest(HttpExchange exchange) throws IOException {
        try {
            String method = exchange.getRequestMethod();
            if (!"GET".equals(method) && !"HEAD".equals(method)) {
                exchange.sendResponseHeaders(405, -1);
                return;
            }
            if (!settings.path().equals(exchange.getRequestURI().getRawPath())) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            if (!Files.isRegularFile(zipFile)) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            // 重建可能替换路径指向的 ZIP，长度和内容必须来自同一个打开的文件。
            try (FileChannel file = FileChannel.open(zipFile)) {
                long size = file.size();
                exchange.getResponseHeaders().set("Content-Type", "application/zip");
                exchange.getResponseHeaders().set("Cache-Control", "no-store");
                if ("HEAD".equals(method)) {
                    exchange.getResponseHeaders().set("Content-Length", Long.toString(size));
                    exchange.sendResponseHeaders(200, -1);
                    return;
                }
                exchange.sendResponseHeaders(200, size);
                try (OutputStream out = exchange.getResponseBody()) {
                    Channels.newInputStream(file).transferTo(out);
                }
            }
        } finally {
            exchange.close();
        }
    }
}
