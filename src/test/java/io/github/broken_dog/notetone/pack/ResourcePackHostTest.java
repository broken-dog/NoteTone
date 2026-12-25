package io.github.broken_dog.notetone.pack;

import io.github.broken_dog.notetone.TestLog;
import io.github.broken_dog.notetone.config.ResourcePackSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResourcePackHostTest {

    @TempDir
    Path tempDir;

    @Test
    void servesEmbeddedZipOverHttp() throws Exception {
        Path zip = tempDir.resolve("notetone-resourcepack.zip");
        byte[] payload = "PK-fake-zip-content".getBytes();
        Files.write(zip, payload);
        TestLog log = new TestLog();
        ResourcePackSettings settings = new ResourcePackSettings(false, "", "",
                "127.0.0.1", 0, "/notetone/notetone-resourcepack.zip", "127.0.0.1");
        ResourcePackHost host = new ResourcePackHost(settings, "", zip, log.logger);
        try {
            host.start();
            String url = host.packUrl();
            assertNotNull(url);
            assertTrue(url.startsWith("http://127.0.0.1:"), url);

            HttpClient client = HttpClient.newHttpClient();
            HttpResponse<byte[]> response = client.send(
                    HttpRequest.newBuilder(URI.create(url)).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(200, response.statusCode());
            assertArrayEquals(payload, response.body());
            assertTrue(response.headers().firstValue("content-type").orElse("").contains("application/zip"));

            HttpResponse<byte[]> head = client.send(
                    HttpRequest.newBuilder(URI.create(url))
                            .method("HEAD", HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(200, head.statusCode());

            HttpResponse<Void> missing = client.send(
                    HttpRequest.newBuilder(URI.create(url + "-nope")).GET().build(),
                    HttpResponse.BodyHandlers.discarding());
            assertEquals(404, missing.statusCode());

            HttpResponse<Void> post = client.send(
                    HttpRequest.newBuilder(URI.create(url)).POST(HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.discarding());
            assertEquals(405, post.statusCode());
        } finally {
            host.stop();
        }
        assertNull(host.packUrl());
    }

    @Test
    void usesConfiguredPublicUrlWithoutStartingServer() {
        TestLog log = new TestLog();
        ResourcePackSettings settings = new ResourcePackSettings(false, "",
                "https://packs.example.com/notetone.zip",
                "0.0.0.0", 8123, "/notetone/notetone-resourcepack.zip", "");
        ResourcePackHost host = new ResourcePackHost(settings, "", tempDir.resolve("missing.zip"), log.logger);

        host.start();

        assertEquals("https://packs.example.com/notetone.zip", host.packUrl());
        host.stop();
        assertNull(host.packUrl());
    }

    @Test
    void warnsAndDisablesDistributionWhenHostCannotBeResolved() {
        TestLog log = new TestLog();
        ResourcePackSettings settings = new ResourcePackSettings(false, "", "",
                "0.0.0.0", 0, "/notetone/notetone-resourcepack.zip", "");
        ResourcePackHost host = new ResourcePackHost(settings, "", tempDir.resolve("missing.zip"), log.logger);
        try {
            host.start();

            assertNull(host.packUrl());
            assertTrue(log.messages.stream().anyMatch(m -> m.contains("无法确定客户端可访问的资源包地址")));
        } finally {
            host.stop();
        }
    }
}
