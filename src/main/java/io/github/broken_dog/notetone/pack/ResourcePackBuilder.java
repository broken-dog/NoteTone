package io.github.broken_dog.notetone.pack;

import io.github.broken_dog.notetone.instrument.Instrument;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class ResourcePackBuilder {

    /** Minecraft 1.21.11 资源包格式；1.21.9+ 使用 min_format/max_format。 */
    public static final int PACK_FORMAT = 75;

    // 固定 ZIP 条目的本地时间，避免构建时间和系统时区影响资源包哈希。
    private static final LocalDateTime ZIP_ENTRY_TIME = LocalDateTime.of(2000, 1, 1, 0, 0);

    private final Path resourcePackDirectory;

    public ResourcePackBuilder(Path dataFolder) {
        this.resourcePackDirectory = dataFolder.resolve("resourcepack");
    }

    public Path zipFile() {
        return resourcePackDirectory.resolve("notetone-resourcepack.zip");
    }

    public PackArtifact build(Collection<Instrument> instruments) throws IOException {
        try (PreparedPack prepared = prepare(instruments, () -> false)) {
            return prepared.commit();
        }
    }

    /** 只写中间目录和临时 ZIP。调用者负责提交或关闭结果，同一目录只允许一次构建。 */
    public PreparedPack prepare(Collection<Instrument> instruments, BooleanSupplier cancelled) throws IOException {
        checkCancelled(cancelled);
        Path generated = resourcePackDirectory.resolve("generated");
        deleteRecursively(generated, cancelled);
        Files.createDirectories(generated);

        Path assetsDirectory = generated.resolve("assets").resolve(Instrument.SOUND_NAMESPACE);
        Path soundsDirectory = assetsDirectory.resolve("sounds");
        Files.createDirectories(soundsDirectory);

        StringBuilder soundsJson = new StringBuilder("{\n");
        int soundCount = 0;
        for (Instrument instrument : instruments) {
            for (int note = Instrument.LOWEST_NOTE; note <= Instrument.HIGHEST_NOTE; note++) {
                if (!instrument.isNoteAvailable(note)) {
                    continue;
                }
                checkCancelled(cancelled);
                Path target = soundsDirectory
                        .resolve(instrument.name())
                        .resolve(Instrument.fileName(note));
                Files.createDirectories(target.getParent());
                Files.copy(instrument.noteFile(note), target, StandardCopyOption.REPLACE_EXISTING);
                if (soundCount > 0) {
                    soundsJson.append(",\n");
                }
                appendSoundEvent(soundsJson, instrument, note);
                soundCount++;
            }
        }
        soundsJson.append("\n}\n");

        Files.writeString(assetsDirectory.resolve("sounds.json"), soundsJson.toString(), StandardCharsets.UTF_8);
        Files.writeString(generated.resolve("pack.mcmeta"), packMeta(), StandardCharsets.UTF_8);

        Path tempZip = Files.createTempFile(resourcePackDirectory, "notetone-resourcepack", ".zip.tmp");
        try {
            writeZip(generated, tempZip, cancelled);
            PackArtifact artifact = new PackArtifact(zipFile(), sha1Hex(tempZip, cancelled), soundCount, Files.size(tempZip));
            return new PreparedPack(tempZip, artifact);
        } catch (IOException | RuntimeException | Error failure) {
            try {
                Files.deleteIfExists(tempZip);
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    /** 临时 ZIP 在正式替换前由本对象持有。 */
    public static final class PreparedPack implements AutoCloseable {
        private Path temporary;
        private final PackArtifact artifact;

        private PreparedPack(Path temporary, PackArtifact artifact) {
            this.temporary = temporary;
            this.artifact = artifact;
        }

        public PackArtifact commit() throws IOException {
            if (temporary == null) {
                throw new IllegalStateException("临时资源包已提交或关闭");
            }
            replaceFile(temporary, artifact.zipFile());
            temporary = null;
            return artifact;
        }

        @Override
        public void close() throws IOException {
            if (temporary != null) {
                Files.deleteIfExists(temporary);
                temporary = null;
            }
        }
    }

    private static void checkCancelled(BooleanSupplier cancelled) throws InterruptedIOException {
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) {
            throw new InterruptedIOException("资源包构建已取消");
        }
    }

    private static void appendSoundEvent(StringBuilder json, Instrument instrument, int note) {
        float entryVolume = instrument.volume() / Instrument.PLAYBACK_VOLUME;
        json.append("  \"").append(instrument.soundEventName(note)).append("\": {\n")
                .append("    \"sounds\": [\n")
                .append("      {\n")
                .append("        \"name\": \"").append(instrument.soundFileReference(note)).append("\",\n")
                .append("        \"volume\": ").append(Float.toString(entryVolume)).append(",\n")
                .append("        \"attenuation_distance\": ").append(Instrument.ATTENUATION_DISTANCE).append("\n")
                .append("      }\n")
                .append("    ]\n")
                .append("  }");
    }

    private static String packMeta() {
        return String.format(Locale.ROOT, """
                {
                  "pack": {
                    "description": "NoteTone resource pack",
                    "min_format": %d,
                    "max_format": %d
                  }
                }
                """, PACK_FORMAT, PACK_FORMAT);
    }

    private static void writeZip(Path sourceDirectory, Path zipFile, BooleanSupplier cancelled) throws IOException {
        List<Path> files;
        try (Stream<Path> walk = Files.walk(sourceDirectory)) {
            files = walk.filter(Files::isRegularFile).sorted().toList();
        }
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zipFile))) {
            for (Path file : files) {
                checkCancelled(cancelled);
                String entryName = sourceDirectory.relativize(file).toString().replace('\\', '/');
                ZipEntry entry = new ZipEntry(entryName);
                entry.setTimeLocal(ZIP_ENTRY_TIME);
                out.putNextEntry(entry);
                Files.copy(file, out);
                out.closeEntry();
            }
        }
    }

    private static void replaceFile(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void deleteRecursively(Path root, BooleanSupplier cancelled) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path path : walk.sorted(Comparator.reverseOrder()).toList()) {
                checkCancelled(cancelled);
                Files.deleteIfExists(path);
            }
        }
    }

    private static String sha1Hex(Path file, BooleanSupplier cancelled) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-1");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-1 algorithm is unavailable", e);
        }
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                checkCancelled(cancelled);
                digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
