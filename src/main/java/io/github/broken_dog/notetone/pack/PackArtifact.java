package io.github.broken_dog.notetone.pack;

import java.nio.file.Path;

public record PackArtifact(Path zipFile, String sha1, int soundCount, long sizeBytes) {
}
