package io.github.broken_dog.notetone.config;

public record ResourcePackSettings(
        boolean required,
        String prompt,
        String publicUrl,
        String bindAddress,
        int port,
        String path,
        String advertisedHost,
        HttpMode httpMode
) {
    public enum HttpMode { AUTO, ENABLED, DISABLED }

    public ResourcePackSettings(boolean required, String prompt, String publicUrl, String bindAddress,
                                int port, String path, String advertisedHost) {
        this(required, prompt, publicUrl, bindAddress, port, path, advertisedHost, HttpMode.AUTO);
    }

    public boolean shouldStartHttp() {
        return httpMode == HttpMode.ENABLED || (httpMode == HttpMode.AUTO && publicUrl.isEmpty());
    }
}
