package io.github.broken_dog.notetone;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NoteToneRuntimeTest {

    @TempDir
    Path tempDir;

    @Test
    void reloadFailureKeepsCurrentStateAndSuccessSwapsRegistry() throws Exception {
        Path configFile = tempDir.resolve("config.yml");
        Files.writeString(configFile, """
                resource-pack:
                  public-url: https://packs.example.com/notetone.zip
                instruments:
                  piano:
                    blocks: []
                """);
        TestLog log = new TestLog();
        NoteToneRuntime runtime = new NoteToneRuntime(tempDir, "", log.logger);
        try {
            assertEquals(1, runtime.registry().instruments().size());
            assertEquals("https://packs.example.com/notetone.zip", runtime.packUrl());
            assertEquals(0, runtime.currentArtifact().soundCount());

            Files.writeString(configFile, "instruments: [unclosed");
            NoteToneRuntime.OperationResult failed = runtime.reload();

            assertFalse(failed.success());
            assertEquals(1, runtime.registry().instruments().size());
            assertEquals("https://packs.example.com/notetone.zip", runtime.packUrl());

            Files.writeString(configFile, """
                    resource-pack:
                      public-url: https://packs.example.com/notetone.zip
                    instruments:
                      violin:
                        blocks: []
                    """);
            NoteToneRuntime.OperationResult reloaded = runtime.reload();

            assertTrue(reloaded.success());
            assertEquals(1, runtime.registry().instruments().size());
            assertEquals("violin", runtime.registry().instruments().iterator().next().name());
        } finally {
            runtime.shutdown();
        }
    }
}
