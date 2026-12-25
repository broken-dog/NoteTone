package io.github.broken_dog.notetone.pack;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.broken_dog.notetone.config.ResourcePackSettings;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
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

    public void start() {
        if (!settings.publicUrl().isEmpty()) {
            packUrl = settings.publicUrl();
            logger.info("使用外部资源包地址: " + packUrl);
            return;
        }

        String advertisedHost = resolveAdvertisedHost();
        if (advertisedHost == null) {
            logger.warning("无法确定客户端可访问的资源包地址，请配置 resource-pack.public-url 或 resource-pack.advertised-host"
                    + "（或服务端 server-ip）；本次不启用资源包下发");
            return;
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

        packUrl = buildUrl(advertisedHost, server.getAddress().getPort(), settings.path());
        logger.info("内置资源包 HTTP 服务已启动: " + packUrl);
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
            long size = Files.size(zipFile);
            exchange.getResponseHeaders().set("Content-Type", "application/zip");
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            if ("HEAD".equals(method)) {
                exchange.getResponseHeaders().set("Content-Length", Long.toString(size));
                exchange.sendResponseHeaders(200, -1);
                return;
            }
            exchange.sendResponseHeaders(200, size);
            try (OutputStream out = exchange.getResponseBody()) {
                Files.copy(zipFile, out);
            }
        } finally {
            exchange.close();
        }
    }
}
