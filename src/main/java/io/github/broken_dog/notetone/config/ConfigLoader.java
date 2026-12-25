package io.github.broken_dog.notetone.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;
import java.util.regex.Pattern;

public final class ConfigLoader {

    private static final Pattern INSTRUMENT_NAME = Pattern.compile("[a-z0-9_-]+");
    private static final float DEFAULT_VOLUME = 1.0F;

    private ConfigLoader() {
    }

    /**
     * 读取 config.yml；文件无法解析时返回空配置，保证插件仍可继续启动。
     */
    public static YamlConfiguration readConfigFile(File file, Logger logger) {
        YamlConfiguration config = new YamlConfiguration();
        try {
            config.load(file);
        } catch (IOException | InvalidConfigurationException e) {
            logger.severe("无法读取配置文件 " + file.getName() + "：" + e.getMessage());
            return new YamlConfiguration();
        }
        return config;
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
}
