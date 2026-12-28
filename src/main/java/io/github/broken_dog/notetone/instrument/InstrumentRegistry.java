package io.github.broken_dog.notetone.instrument;

import io.github.broken_dog.notetone.config.InstrumentConfig;
import org.bukkit.Material;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

/** 音色注册和音频加载 */
public final class InstrumentRegistry {

    private final Map<String, Instrument> byName;
    private final Map<Material, Instrument> byBlock;

    private InstrumentRegistry(Map<String, Instrument> byName, Map<Material, Instrument> byBlock) {
        this.byName = Collections.unmodifiableMap(new LinkedHashMap<>(byName));
        this.byBlock = Collections.unmodifiableMap(new LinkedHashMap<>(byBlock));
    }

    public static InstrumentRegistry empty() {
        return new InstrumentRegistry(Map.of(), Map.of());
    }

    public static InstrumentRegistry load(Path instrumentsDirectory, List<InstrumentConfig> configs, Logger logger) {
        Map<String, Instrument> byName = new LinkedHashMap<>();
        Map<Material, Instrument> byBlock = new LinkedHashMap<>();

        for (InstrumentConfig config : configs) {
            Instrument instrument = scanNotes(config, instrumentsDirectory.resolve(config.name()), logger);
            byName.put(config.name(), instrument);

            for (String blockName : config.blocks()) {
                Material material = Material.matchMaterial(blockName);
                if (material == null) {
                    logger.warning("音色 \"" + config.name() + "\" 的方块 \"" + blockName + "\" 不存在，已忽略");
                    continue;
                }
                if (!material.isBlock() || material.isAir()) {
                    logger.warning("音色 \"" + config.name() + "\" 的方块 \"" + blockName + "\" 不是可放置的方块，已忽略");
                    continue;
                }
                Instrument existing = byBlock.putIfAbsent(material, instrument);
                if (existing != null && existing != instrument) {
                    logger.warning("方块 " + material.name() + " 已映射到音色 \"" + existing.name()
                            + "\"，音色 \"" + config.name() + "\" 的映射已忽略");
                }
            }
        }

        return new InstrumentRegistry(byName, byBlock);
    }

    public Instrument get(String name) {
        return byName.get(name);
    }

    public Instrument instrumentFor(Material material) {
        return byBlock.get(material);
    }

    public Collection<Instrument> instruments() {
        return byName.values();
    }

    public List<Material> blocksFor(Instrument instrument) {
        List<Material> blocks = new ArrayList<>();
        for (Map.Entry<Material, Instrument> entry : byBlock.entrySet()) {
            if (entry.getValue() == instrument) {
                blocks.add(entry.getKey());
            }
        }
        return blocks;
    }

    public int mappedBlockCount() {
        return byBlock.size();
    }

    private static Instrument scanNotes(InstrumentConfig config, Path directory, Logger logger) {
        boolean[] available = new boolean[Instrument.NOTE_COUNT];
        String name = config.name();

        if (!Files.isDirectory(directory)) {
            logger.warning("音色 \"" + name + "\" 的音频目录不存在: " + directory
                    + "（需要 00.ogg ~ 24.ogg），该音色的音高将回退到原版");
            return new Instrument(name, config.volume(), directory, available);
        }

        List<Integer> missing = new ArrayList<>();
        List<Integer> invalid = new ArrayList<>();
        List<Integer> unreadable = new ArrayList<>();
        List<Integer> multichannel = new ArrayList<>();
        List<Integer> stereo = new ArrayList<>();
        for (int note = Instrument.LOWEST_NOTE; note <= Instrument.HIGHEST_NOTE; note++) {
            Path file = directory.resolve(Instrument.fileName(note));
            if (!Files.isRegularFile(file)) {
                if (Files.notExists(file)) {
                    missing.add(note);
                } else {
                    unreadable.add(note);
                }
                continue;
            }
            switch (OggVorbisInspector.inspect(file)) {
                case MONO -> available[note] = true;
                case STEREO -> {
                    available[note] = true;
                    stereo.add(note);
                }
                case UNSUPPORTED_CHANNELS -> multichannel.add(note);
                case INVALID_HEADER -> invalid.add(note);
                case UNREADABLE -> unreadable.add(note);
            }
        }

        String prefix = "音色 \"" + name + "\" ";
        warnFallback(logger, prefix, "缺少音频文件", missing);
        warnFallback(logger, prefix, "无法读取音频文件", unreadable);
        warnFallback(logger, prefix, "的 Ogg Vorbis 文件头无效或编码不受支持", invalid);
        warnFallback(logger, prefix, "的音频超过两个声道", multichannel);
        if (!stereo.isEmpty()) {
            logger.warning(prefix + "包含双声道音频（" + formatNotes(stereo)
                    + "），可能缺少方向感和距离衰减，建议转换为单声道");
        }
        return new Instrument(name, config.volume(), directory, available);
    }

    private static void warnFallback(Logger logger, String prefix, String reason, List<Integer> notes) {
        if (!notes.isEmpty()) {
            logger.warning(prefix + reason + "（" + formatNotes(notes) + "），这些音高将回退到原版");
        }
    }

    private static String formatNotes(List<Integer> notes) {
        if (notes.size() == Instrument.NOTE_COUNT) {
            return "音高 00 ~ 24，全部 25 个";
        }
        List<String> parts = new ArrayList<>(notes.size());
        for (int note : notes) {
            parts.add(String.format(Locale.ROOT, "%02d", note));
        }
        return "音高 " + String.join(", ", parts);
    }
}
