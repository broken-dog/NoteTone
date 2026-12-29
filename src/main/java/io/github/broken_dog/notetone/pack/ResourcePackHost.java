package io.github.broken_dog.notetone.pack;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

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

    private final String bindAddress;
    private final int port;
    private final String path;
    private final Path zipFile;
    private final Logger logger;

    private HttpServer server;

    public ResourcePackHost(String bindAddress, int port, String path, Path zipFile, Logger logger) {
        this.bindAddress = bindAddress;
        this.port = port;
        this.path = path;
        this.zipFile = zipFile;
        this.logger = logger;
    }

    public boolean isRunning() {
        return server != null;
    }

    /** 未监听时返回 0。 */
    public int boundPort() {
        return server == null ? 0 : server.getAddress().getPort();
    }

    public void start() {
        if (isRunning()) {
            return;
        }
        HttpServer candidate = null;
        try {
            candidate = HttpServer.create(new InetSocketAddress(bindAddress, port), 0);
            candidate.createContext("/", this::handleRequest);
            candidate.start();
            server = candidate;
        } catch (IOException | RuntimeException e) {
            if (candidate != null) {
                candidate.stop(0);
            }
            logger.severe("无法启动内置资源包 HTTP 服务（" + bindAddress + ":" + port + "）：" + e.getMessage());
            return;
        }
        logger.info("内置资源包 HTTP 服务已启动: " + server.getAddress() + path);
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
            logger.info("内置资源包 HTTP 服务已停止");
        }
    }

    private void handleRequest(HttpExchange exchange) throws IOException {
        try {
            String method = exchange.getRequestMethod();
            if (!"GET".equals(method) && !"HEAD".equals(method)) {
                exchange.sendResponseHeaders(405, -1);
                return;
            }
            if (!path.equals(exchange.getRequestURI().getRawPath())) {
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
