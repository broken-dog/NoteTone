package io.github.broken_dog.notetone.pack;

import io.github.broken_dog.notetone.TestLog;
import io.github.broken_dog.notetone.config.ResourcePackSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResourcePackServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void reconfigureRestartsHostOnlyWhenHostingChanges() throws Exception {
        Path zip = tempDir.resolve("pack.zip");
        Files.write(zip, new byte[]{'P', 'K'});
        TestLog log = new TestLog();
        ResourcePackSettings initial = new ResourcePackSettings(false, "A", "",
                "127.0.0.1", 0, "/notetone/pack.zip", "127.0.0.1");
        ResourcePackService service = new ResourcePackService(initial, zip, "", log.logger);
        try {
            service.start();
            String url = service.packUrl();
            assertNotNull(url);

            // 仅 required/prompt 变化：不重启托管，地址不变
            ResourcePackSettings promptChanged = new ResourcePackSettings(true, "B", "",
                    "127.0.0.1", 0, "/notetone/pack.zip", "127.0.0.1");
            service.reconfigure(promptChanged);
            assertEquals(url, service.packUrl());

            // 托管设置变化：重启托管并应用新主机名
            ResourcePackSettings hostChanged = new ResourcePackSettings(true, "B", "",
                    "127.0.0.1", 0, "/notetone/pack.zip", "localhost");
            service.reconfigure(hostChanged);
            assertNotNull(service.packUrl());
            assertTrue(service.packUrl().startsWith("http://localhost:"), service.packUrl());
        } finally {
            service.stop();
        }
        assertNull(service.packUrl());
    }

    @Test
    void reconfigureRetriesFailedBindWithUnchangedSettings() throws Exception {
        Path zip = tempDir.resolve("pack.zip");
        byte[] bytes = {'P', 'K'};
        Files.write(zip, bytes);
        try (ServerSocket blocker = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
             HttpClient client = HttpClient.newHttpClient()) {
            int port = blocker.getLocalPort();
            ResourcePackSettings settings = new ResourcePackSettings(false, "", "",
                    "127.0.0.1", port, "/pack.zip", "127.0.0.1");
            ResourcePackService service = new ResourcePackService(settings, zip, "", new TestLog().logger);
            try {
                service.start();
                assertFalse(service.isHttpRunning());
                assertNull(service.packUrl());
                service.reconfigure(settings);
                assertFalse(service.isHttpRunning());

                blocker.close();
                service.reconfigure(settings);
                assertTrue(service.isHttpRunning());
                assertEquals("http://127.0.0.1:" + port + "/pack.zip", service.packUrl());
                HttpRequest request = HttpRequest.newBuilder(URI.create(service.packUrl())).GET().build();
                HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
                assertEquals(200, response.statusCode());
                assertArrayEquals(bytes, response.body());
            } finally {
                service.stop();
            }
            assertFalse(service.isHttpRunning());
        }
    }

    @Test
    void reconfigureAppliesPublicUrl() throws Exception {
        Path zip = tempDir.resolve("pack.zip");
        Files.write(zip, new byte[]{'P', 'K'});
        TestLog log = new TestLog();
        ResourcePackSettings embedded = new ResourcePackSettings(false, "A", "",
                "127.0.0.1", 0, "/notetone/pack.zip", "127.0.0.1");
        ResourcePackService service = new ResourcePackService(embedded, zip, "", log.logger);
        try {
            service.start();
            assertNotNull(service.packUrl());

            service.reconfigure(new ResourcePackSettings(false, "A", "https://packs.example.com/notetone.zip",
                    "127.0.0.1", 0, "/notetone/pack.zip", "127.0.0.1"));

            assertEquals("https://packs.example.com/notetone.zip", service.packUrl());
        } finally {
            service.stop();
        }
    }

    @Test
    void reconfigureTogglesProxyBackendWithoutChangingPublicUrl() throws Exception {
        Path zip = tempDir.resolve("pack.zip");
        byte[] bytes = {'P', 'K'};
        Files.write(zip, bytes);
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        int port;
        try (ServerSocket socket = new ServerSocket(0, 1, loopback)) {
            port = socket.getLocalPort();
        }
        String url = "https://packs.example.com/public.zip";
        ResourcePackSettings external = new ResourcePackSettings(false, "", url,
                "127.0.0.1", port, "/local.zip", "", ResourcePackSettings.HttpMode.DISABLED);
        ResourcePackService service = new ResourcePackService(external, zip, "", new TestLog().logger);
        try (HttpClient client = HttpClient.newHttpClient()) {
            service.start();
            assertEquals(url, service.packUrl());
            service.reconfigure(external);
            assertFalse(service.isHttpRunning());
            assertEquals(url, service.packUrl());
            service.reconfigure(new ResourcePackSettings(false, "", url,
                    "127.0.0.1", port, "/local.zip", "", ResourcePackSettings.HttpMode.ENABLED));
            assertEquals(url, service.packUrl());
            URI local = URI.create("http://127.0.0.1:" + port + "/local.zip");
            HttpResponse<byte[]> response = client.send(HttpRequest.newBuilder(local).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(200, response.statusCode());
            assertArrayEquals(bytes, response.body());

            service.reconfigure(external);
            assertEquals(url, service.packUrl());
            try (ServerSocket socket = new ServerSocket(port, 1, loopback)) {
                assertEquals(port, socket.getLocalPort());
            }
            service.reconfigure(new ResourcePackSettings(false, "", "",
                    "127.0.0.1", port, "/local.zip", "localhost", ResourcePackSettings.HttpMode.DISABLED));
            assertNull(service.packUrl());
        } finally {
            service.stop();
        }
    }
}
