package io.github.broken_dog.notetone.pack;

import io.github.broken_dog.notetone.TestLog;
import io.github.broken_dog.notetone.config.ResourcePackSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
}
