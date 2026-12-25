package io.github.broken_dog.notetone.instrument;

import io.github.broken_dog.notetone.TestLog;
import io.github.broken_dog.notetone.config.InstrumentConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InstrumentRegistryTest {

    @TempDir
    Path tempDir;

    @Test
    void warnsOncePerInstrumentFromLoadAndRecordsAvailability() throws Exception {
        Path pianoDir = tempDir.resolve("instruments").resolve("piano");
        Files.createDirectories(pianoDir);
        Files.write(pianoDir.resolve("00.ogg"), new byte[]{'O', 'g', 'g', 'S'});
        Files.write(pianoDir.resolve("01.ogg"), "not an ogg".getBytes());

        TestLog log = new TestLog();
        InstrumentRegistry registry = InstrumentRegistry.load(tempDir.resolve("instruments"),
                List.of(new InstrumentConfig("piano", List.of(), 1.0F)), log.logger);

        Instrument piano = registry.get("piano");
        assertNotNull(piano);
        assertTrue(piano.isNoteAvailable(0));
        assertFalse(piano.isNoteAvailable(1));
        assertFalse(piano.isNoteAvailable(2));
        assertEquals(1, piano.availableNoteCount());
        assertEquals(2, log.messages.size());
        assertTrue(log.messages.stream()
                .anyMatch(m -> m.contains("无法识别为 OGG") && m.contains("01")));
        assertTrue(log.messages.stream()
                .anyMatch(m -> m.contains("缺少音频文件") && m.contains("02") && m.contains("24")));
    }

    @Test
    void warnsOnceWhenAudioDirectoryIsMissing() {
        TestLog log = new TestLog();
        InstrumentRegistry registry = InstrumentRegistry.load(tempDir.resolve("instruments"),
                List.of(new InstrumentConfig("violin", List.of(), 1.0F)), log.logger);

        Instrument violin = registry.get("violin");
        assertNotNull(violin);
        assertEquals(0, violin.availableNoteCount());
        assertEquals(1, log.messages.size());
        assertTrue(log.messages.getFirst().contains("音频目录不存在"));
    }

    @Test
    void reportsAllMissingNotesInOneWarning() throws Exception {
        Files.createDirectories(tempDir.resolve("instruments").resolve("guitar"));
        TestLog log = new TestLog();

        InstrumentRegistry registry = InstrumentRegistry.load(tempDir.resolve("instruments"),
                List.of(new InstrumentConfig("guitar", List.of(), 1.0F)), log.logger);

        assertEquals(0, registry.get("guitar").availableNoteCount());
        assertEquals(1, log.messages.size());
        assertTrue(log.messages.getFirst().contains("全部 25 个"));
    }
}
