package io.github.broken_dog.notetone.config;

import io.github.broken_dog.notetone.config.ResourcePackSettings.HttpMode;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.logging.Logger;
import java.util.regex.Pattern;

public final class ConfigLoader {

    private static final Pattern INSTRUMENT_NAME = Pattern.compile("[a-z0-9_-]+");
    private static final float DEFAULT_VOLUME = 1.0F;

    private static final boolean DEFAULT_PACK_REQUIRED = false;
    private static final String DEFAULT_PACK_PROMPT = "NoteTone 音色资源包";
    private static final String DEFAULT_PUBLIC_URL = "";
    private static final String DEFAULT_BIND_ADDRESS = "0.0.0.0";
    private static final int DEFAULT_PORT = 8123;
    private static final String DEFAULT_PATH = "/notetone/notetone-resourcepack.zip";
    private static final String DEFAULT_ADVERTISED_HOST = "";
    private static final Pattern PACK_PATH = Pattern.compile("/[A-Za-z0-9._~/-]*");
    private static final Pattern HOST_PATTERN = Pattern.compile("[A-Za-z0-9._:\\[\\]-]+");

    private ConfigLoader() {
    }

    /**
     * 读取 config.yml；文件无法解析时记录错误并返回空结果，由调用方决定保留旧状态还是使用默认值。
     */
    public static Optional<YamlConfiguration> readConfigFile(File file, Logger logger) {
        YamlConfiguration config = new YamlConfiguration();
        try {
            config.load(file);
        } catch (IOException | InvalidConfigurationException e) {
            logger.severe("无法读取配置文件 " + file.getName() + "：" + e.getMessage());
            return Optional.empty();
        }
        return Optional.of(config);
    }

    public static List<InstrumentConfig> loadInstruments(YamlConfiguration config, Logger logger) {
        Object raw = config.get("instruments");
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof ConfigurationSection instruments)) {
            logger.warning("配置项 instruments 必须是一个映射（音色名 -> 配置），已忽略");
            return List.of();
        }

        List<InstrumentConfig> result = new ArrayList<>();
        for (String name : instruments.getKeys(false)) {
            if (!INSTRUMENT_NAME.matcher(name).matches()) {
                logger.warning("音色名 \"" + name + "\" 非法（仅允许小写字母、数字、下划线和连字符），已忽略");
                continue;
            }
            if (!(instruments.get(name) instanceof ConfigurationSection section)) {
                logger.warning("音色 \"" + name + "\" 的配置不是映射，已忽略");
                continue;
            }
            result.add(new InstrumentConfig(name, readBlocks(name, section, logger), readVolume(name, section, logger)));
        }
        return result;
    }

    private static List<String> readBlocks(String name, ConfigurationSection section, Logger logger) {
        Object raw = section.get("blocks");
        if (raw == null) {
            logger.warning("音色 \"" + name + "\" 未配置 blocks，该音色不会通过音符盒触发");
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            logger.warning("音色 \"" + name + "\" 的 blocks 必须是方块列表，已忽略");
            return List.of();
        }

        List<String> blocks = new ArrayList<>();
        for (Object entry : list) {
            if (!(entry instanceof String block) || block.isBlank()) {
                logger.warning("音色 \"" + name + "\" 的 blocks 中存在无效项，已忽略该方块");
                continue;
            }
            blocks.add(block.trim());
        }
        return blocks;
    }

    private static float readVolume(String name, ConfigurationSection section, Logger logger) {
        if (!section.contains("volume")) {
            return DEFAULT_VOLUME;
        }
        Object raw = section.get("volume");
        if (!(raw instanceof Number number)) {
            logger.warning("音色 \"" + name + "\" 的 volume 不是数字，将使用默认值 1.0");
            return DEFAULT_VOLUME;
        }
        double value = number.doubleValue();
        if (!(value > 0.0 && value <= 1.0)) {
            logger.warning("音色 \"" + name + "\" 的 volume 必须在 (0, 1] 范围内，将使用默认值 1.0");
            return DEFAULT_VOLUME;
        }
        return (float) value;
    }

    public static ResourcePackSettings loadResourcePack(YamlConfiguration config, Logger logger) {
        Object raw = config.get("resource-pack");
        if (raw == null) {
            return defaultResourcePack(HttpMode.AUTO);
        }
        if (!(raw instanceof ConfigurationSection section)) {
            logger.warning("配置项 resource-pack 必须是一个映射，已停用内置 HTTP 和资源包下发");
            return disabledResourcePack();
        }
        HttpMode mode = readHttpMode(section, logger);
        Optional<String> publicUrl = readPublicUrl(section, logger);
        if (publicUrl.isEmpty()) {
            mode = HttpMode.DISABLED;
        }
        return new ResourcePackSettings(
                readPackRequired(section, logger),
                readPackPrompt(section, logger),
                publicUrl.orElse(""),
                readBindAddress(section, logger),
                readPort(section, logger),
                readPath(section, logger),
                readAdvertisedHost(section, logger),
                mode
        );
    }

    public static ResourcePackSettings disabledResourcePack() {
        return defaultResourcePack(HttpMode.DISABLED);
    }

    private static ResourcePackSettings defaultResourcePack(HttpMode mode) {
        return new ResourcePackSettings(
                DEFAULT_PACK_REQUIRED,
                DEFAULT_PACK_PROMPT,
                DEFAULT_PUBLIC_URL,
                DEFAULT_BIND_ADDRESS,
                DEFAULT_PORT,
                DEFAULT_PATH,
                DEFAULT_ADVERTISED_HOST,
                mode
        );
    }

    private static boolean readPackRequired(ConfigurationSection section, Logger logger) {
        if (!section.contains("required")) {
            return DEFAULT_PACK_REQUIRED;
        }
        if (section.get("required") instanceof Boolean required) {
            return required;
        }
        logger.warning("resource-pack.required 必须是 true 或 false，已使用默认值 false");
        return DEFAULT_PACK_REQUIRED;
    }

    private static String readPackPrompt(ConfigurationSection section, Logger logger) {
        if (!section.contains("prompt")) {
            return DEFAULT_PACK_PROMPT;
        }
        Object raw = section.get("prompt");
        if (raw == null) {
            return "";
        }
        if (!(raw instanceof String prompt)) {
            logger.warning("resource-pack.prompt 必须是字符串，已使用默认值");
            return DEFAULT_PACK_PROMPT;
        }
        return prompt.trim();
    }

    private static HttpMode readHttpMode(ConfigurationSection section, Logger logger) {
        Object raw = section.get("http-enabled");
        if (raw == null) {
            return HttpMode.AUTO;
        }
        return switch (raw.toString().trim().toLowerCase(java.util.Locale.ROOT)) {
            case "auto" -> HttpMode.AUTO;
            case "true" -> HttpMode.ENABLED;
            case "false" -> HttpMode.DISABLED;
            default -> {
                logger.warning("resource-pack.http-enabled 必须是 auto、true 或 false，已停用内置 HTTP");
                yield HttpMode.DISABLED;
            }
        };
    }

    // 空字符串允许自动生成地址，Optional.empty() 表示配置错误，禁止回退到内置服务。
    private static Optional<String> readPublicUrl(ConfigurationSection section, Logger logger) {
        Object raw = section.get("public-url");
        if (raw == null) {
            return Optional.of(DEFAULT_PUBLIC_URL);
        }
        if (raw instanceof String value) {
            String url = value.trim();
            if (url.isEmpty()) {
                return Optional.of("");
            }
            try {
                URI uri = new URI(url);
                int port = uri.getPort();
                if (uri.getHost() != null && !uri.getRawAuthority().endsWith(":")
                        && (port == -1 || (port > 0 && port <= 65535))
                        && ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) {
                    return Optional.of(url);
                }
            } catch (URISyntaxException ignored) {
                // 统一在下方报告，避免记录地址中的敏感参数。
            }
        }
        logger.warning("resource-pack.public-url 必须是有效的 HTTP/HTTPS 地址，已停用内置 HTTP 和资源包下发");
        return Optional.empty();
    }

    private static String readBindAddress(ConfigurationSection section, Logger logger) {
        if (!section.contains("bind-address")) {
            return DEFAULT_BIND_ADDRESS;
        }
        if (!(section.get("bind-address") instanceof String value) || value.isBlank()) {
            logger.warning("resource-pack.bind-address 必须是非空字符串，已使用默认值 " + DEFAULT_BIND_ADDRESS);
            return DEFAULT_BIND_ADDRESS;
        }
        return value.trim();
    }

    private static int readPort(ConfigurationSection section, Logger logger) {
        if (!section.contains("port")) {
            return DEFAULT_PORT;
        }
        if (section.get("port") instanceof Number number) {
            double value = number.doubleValue();
            int port = number.intValue();
            if (value == port && port >= 1 && port <= 65535) {
                return port;
            }
        }
        logger.warning("resource-pack.port 必须是 1~65535 的整数，已使用默认值 " + DEFAULT_PORT);
        return DEFAULT_PORT;
    }

    private static String readPath(ConfigurationSection section, Logger logger) {
        if (!section.contains("path")) {
            return DEFAULT_PATH;
        }
        if (section.get("path") instanceof String value && PACK_PATH.matcher(value.trim()).matches()) {
            return value.trim();
        }
        logger.warning("resource-pack.path 必须以 / 开头且只包含字母、数字和 . _ ~ / -，已使用默认值 " + DEFAULT_PATH);
        return DEFAULT_PATH;
    }

    private static String readAdvertisedHost(ConfigurationSection section, Logger logger) {
        if (!section.contains("advertised-host")) {
            return DEFAULT_ADVERTISED_HOST;
        }
        Object raw = section.get("advertised-host");
        if (raw == null) {
            return "";
        }
        if (!(raw instanceof String value)) {
            logger.warning("resource-pack.advertised-host 必须是字符串，已忽略");
            return DEFAULT_ADVERTISED_HOST;
        }
        String host = value.trim();
        if (host.isEmpty()) {
            return "";
        }
        if (!HOST_PATTERN.matcher(host).matches()) {
            logger.warning("resource-pack.advertised-host 不是有效的主机名或 IP，已忽略");
            return DEFAULT_ADVERTISED_HOST;
        }
        return host;
    }
}
