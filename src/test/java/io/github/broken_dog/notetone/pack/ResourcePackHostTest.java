package io.github.broken_dog.notetone.pack;

import io.github.broken_dog.notetone.TestLog;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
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
        String path = "/notetone/notetone-resourcepack.zip";
        ResourcePackHost host = new ResourcePackHost("127.0.0.1", 0, path, zip, log.logger);
        try (HttpClient client = HttpClient.newHttpClient()) {
            host.start();
            assertTrue(host.isRunning());
            int port = host.boundPort();
            assertTrue(port > 0);
            host.start();
            assertEquals(port, host.boundPort());
            String url = "http://127.0.0.1:" + port + path;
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
            assertEquals(Integer.toString(payload.length), head.headers().firstValue("Content-Length").orElse(""));
            assertEquals(0, head.body().length);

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
        host.stop();
        assertFalse(host.isRunning());
        assertEquals(0, host.boundPort());
    }
}
