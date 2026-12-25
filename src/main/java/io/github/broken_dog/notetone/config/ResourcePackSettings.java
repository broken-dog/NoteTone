package io.github.broken_dog.notetone.config;

public record ResourcePackSettings(
        boolean required,
        String prompt,
        String publicUrl,
        String bindAddress,
        int port,
        String path,
        String advertisedHost
) {
}
