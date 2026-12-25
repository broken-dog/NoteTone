package io.github.broken_dog.notetone.instrument;

import io.github.broken_dog.notetone.config.InstrumentConfig;
import org.bukkit.Material;

import java.io.IOException;
import java.io.InputStream;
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

    /** OGG Magic */
    private static final byte[] OGG_SIGNATURE = {'O', 'g', 'g', 'S'};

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
        List<Integer> corrupt = new ArrayList<>();
        for (int note = Instrument.LOWEST_NOTE; note <= Instrument.HIGHEST_NOTE; note++) {
            Path file = directory.resolve(Instrument.fileName(note));
            if (!Files.isRegularFile(file)) {
                missing.add(note);
                continue;
            }
            if (!hasOggSignature(file)) {
                corrupt.add(note);
                continue;
            }
            available[note] = true;
        }

        if (!missing.isEmpty()) {
            logger.warning("音色 \"" + name + "\" 缺少音频文件（" + formatNotes(missing) + "），这些音高将回退到原版");
        }
        if (!corrupt.isEmpty()) {
            logger.warning("音色 \"" + name + "\" 的音频文件无法识别为 OGG（" + formatNotes(corrupt) + "），这些音高将回退到原版");
        }
        return new Instrument(name, config.volume(), directory, available);
    }

    private static boolean hasOggSignature(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            byte[] header = in.readNBytes(OGG_SIGNATURE.length);
            if (header.length != OGG_SIGNATURE.length) {
                return false;
            }
            for (int i = 0; i < OGG_SIGNATURE.length; i++) {
                if (header[i] != OGG_SIGNATURE[i]) {
                    return false;
                }
            }
            return true;
        } catch (IOException e) {
            return false;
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
