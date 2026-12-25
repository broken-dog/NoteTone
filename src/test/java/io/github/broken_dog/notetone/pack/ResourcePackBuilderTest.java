package io.github.broken_dog.notetone.pack;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.broken_dog.notetone.instrument.Instrument;
import io.github.broken_dog.notetone.instrument.TestInstruments;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResourcePackBuilderTest {

    @TempDir
    Path tempDir;

    @Test
    void buildsResourcePackWithExpectedLayoutAndVolume() throws Exception {
        Path dataFolder = tempDir.resolve("NoteTone");
        Path pianoDir = dataFolder.resolve("instruments").resolve("piano");
        Files.createDirectories(pianoDir);
        byte[] note0 = {'O', 'g', 'g', 'S', 1, 2, 3};
        byte[] note5 = {'O', 'g', 'g', 'S', 4, 5, 6};
        Files.write(pianoDir.resolve("00.ogg"), note0);
        Files.write(pianoDir.resolve("05.ogg"), note5);
        Instrument piano = TestInstruments.instrument("piano", 0.8F, pianoDir, 0, 5);

        ResourcePackBuilder builder = new ResourcePackBuilder(dataFolder);
        PackArtifact artifact = builder.build(List.of(piano));

        assertTrue(Files.isRegularFile(artifact.zipFile()));
        assertEquals(2, artifact.soundCount());
        assertEquals(Files.size(artifact.zipFile()), artifact.sizeBytes());
        assertEquals(sha1Hex(Files.readAllBytes(artifact.zipFile())), artifact.sha1());

        Map<String, byte[]> entries = readZip(artifact.zipFile());
        assertTrue(entries.containsKey("pack.mcmeta"));
        assertTrue(entries.containsKey("assets/notetone/sounds.json"));
        assertArrayEquals(note0, entries.get("assets/notetone/sounds/piano/00.ogg"));
        assertArrayEquals(note5, entries.get("assets/notetone/sounds/piano/05.ogg"));
        assertFalse(entries.containsKey("assets/notetone/sounds/piano/01.ogg"));

        JsonObject pack = JsonParser.parseString(new String(entries.get("pack.mcmeta"), StandardCharsets.UTF_8))
                .getAsJsonObject().getAsJsonObject("pack");
        assertEquals(75, pack.get("min_format").getAsInt());
        assertEquals(75, pack.get("max_format").getAsInt());

        JsonObject sounds = JsonParser.parseString(
                        new String(entries.get("assets/notetone/sounds.json"), StandardCharsets.UTF_8))
                .getAsJsonObject();
        assertTrue(sounds.has("piano_0"));
        assertTrue(sounds.has("piano_5"));
        assertFalse(sounds.has("piano_1"));

        JsonObject sound0 = sounds.getAsJsonObject("piano_0")
                .getAsJsonArray("sounds").get(0).getAsJsonObject();
        assertEquals("notetone:piano/00", sound0.get("name").getAsString());
        assertEquals(0.8F / 3.0F, sound0.get("volume").getAsFloat(), 0.0001F);
        assertEquals(0.8F, sound0.get("volume").getAsFloat() * 3.0F, 0.0001F);
        assertEquals(48, sound0.get("attenuation_distance").getAsInt());
    }

    @Test
    void rebuildingUnchangedPackPreservesZipBytesAndHash() throws Exception {
        Path pianoDir = Files.createDirectories(tempDir.resolve("instruments/piano"));
        Files.write(pianoDir.resolve("00.ogg"), new byte[]{'O', 'g', 'g', 'S'});
        List<Instrument> instruments = List.of(TestInstruments.instrument("piano", 1.0F, pianoDir, 0));
        ResourcePackBuilder builder = new ResourcePackBuilder(tempDir);

        PackArtifact first = builder.build(instruments);
        byte[] original = Files.readAllBytes(first.zipFile());
        PackArtifact rebuilt = builder.build(instruments);

        assertArrayEquals(original, Files.readAllBytes(rebuilt.zipFile()));
        assertEquals(first.sha1(), rebuilt.sha1());
        // 连续两次构建可能落在同一 ZIP 时间刻度内，直接检查每个条目的时间。
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(rebuilt.zipFile()))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                assertEquals(LocalDateTime.of(2000, 1, 1, 0, 0), entry.getTimeLocal(), entry.getName());
            }
        }
    }

    @Test
    void rebuildReplacesExistingZipAndDropsRemovedSounds() throws Exception {
        Path dataFolder = tempDir.resolve("NoteTone");
        Path pianoDir = dataFolder.resolve("instruments").resolve("piano");
        Files.createDirectories(pianoDir);
        Files.write(pianoDir.resolve("00.ogg"), new byte[]{'O', 'g', 'g', 'S'});
        Instrument piano = TestInstruments.instrument("piano", 1.0F, pianoDir, 0);
        ResourcePackBuilder builder = new ResourcePackBuilder(dataFolder);

        PackArtifact first = builder.build(List.of(piano));
        assertTrue(Files.isRegularFile(first.zipFile()));

        PackArtifact rebuilt = builder.build(List.of());

        assertTrue(Files.isRegularFile(rebuilt.zipFile()));
        assertEquals(0, rebuilt.soundCount());
        Map<String, byte[]> entries = readZip(rebuilt.zipFile());
        assertFalse(entries.containsKey("assets/notetone/sounds/piano/00.ogg"));
        assertFalse(entries.containsKey("assets/notetone/sounds/piano/01.ogg"));
        assertTrue(entries.containsKey("assets/notetone/sounds.json"));
    }

    @Test
    void buildsEmptyPackWhenThereAreNoSounds() throws Exception {
        Path dataFolder = tempDir.resolve("NoteTone");
        ResourcePackBuilder builder = new ResourcePackBuilder(dataFolder);

        PackArtifact artifact = builder.build(List.of());

        assertTrue(Files.isRegularFile(artifact.zipFile()));
        assertEquals(0, artifact.soundCount());
        Map<String, byte[]> entries = readZip(artifact.zipFile());
        assertTrue(entries.containsKey("pack.mcmeta"));
        JsonObject sounds = JsonParser.parseString(
                        new String(entries.get("assets/notetone/sounds.json"), StandardCharsets.UTF_8))
                .getAsJsonObject();
        assertTrue(sounds.isEmpty());
    }

    private static Map<String, byte[]> readZip(Path zipFile) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (InputStream in = Files.newInputStream(zipFile); ZipInputStream zip = new ZipInputStream(in)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                entries.put(entry.getName(), zip.readAllBytes());
            }
        }
        return entries;
    }

    private static String sha1Hex(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(bytes));
    }
}
