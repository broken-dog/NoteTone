package io.github.broken_dog.notetone.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigLoaderTest {

    @TempDir
    Path tempDir;

    @Test
    void loadsInstrumentsWithVolumeDefaultingSilentlyToOne() throws Exception {
        CapturingLogger capturing = new CapturingLogger();
        YamlConfiguration config = yaml("""
                instruments:
                  piano:
                    blocks:
                      - DIAMOND_BLOCK
                      - minecraft:gold_block
                  violin:
                    blocks:
                      - GOLD_BLOCK
                    volume: 0.8
                """);

        List<InstrumentConfig> instruments = ConfigLoader.loadInstruments(config, capturing.logger);

        assertEquals(2, instruments.size());
        assertEquals("piano", instruments.get(0).name());
        assertEquals(List.of("DIAMOND_BLOCK", "minecraft:gold_block"), instruments.get(0).blocks());
        assertEquals(1.0F, instruments.get(0).volume());
        assertEquals(0.8F, instruments.get(1).volume());
        assertTrue(capturing.messages.isEmpty(), "未配置 volume 时不应有警告: " + capturing.messages);
    }

    @Test
    void warnsAndFallsBackForInvalidVolumeAndSkipsInvalidNames() throws Exception {
        CapturingLogger capturing = new CapturingLogger();
        YamlConfiguration config = yaml("""
                instruments:
                  Piano:
                    blocks:
                      - DIAMOND_BLOCK
                  quiet:
                    blocks:
                      - GOLD_BLOCK
                    volume: 0.0
                  loud:
                    blocks:
                      - EMERALD_BLOCK
                    volume: 1.5
                  text:
                    blocks:
                      - GOLD_BLOCK
                    volume: oops
                  missing_blocks: {}
                """);

        List<InstrumentConfig> instruments = ConfigLoader.loadInstruments(config, capturing.logger);

        assertEquals(List.of("quiet", "loud", "text", "missing_blocks"),
                instruments.stream().map(InstrumentConfig::name).toList());
        for (InstrumentConfig instrument : instruments) {
            assertEquals(1.0F, instrument.volume());
        }
        assertTrue(instruments.get(3).blocks().isEmpty());
        assertTrue(capturing.messages.stream().anyMatch(m -> m.contains("音色名 \"Piano\" 非法")));
        assertEquals(3, capturing.messages.stream()
                .filter(m -> m.contains("volume") && m.contains("默认值 1.0")).count());
        assertTrue(capturing.messages.stream().anyMatch(m -> m.contains("未配置 blocks")));
    }

    @Test
    void returnsEmptyWhenInstrumentsIsNotAMapping() throws Exception {
        CapturingLogger capturing = new CapturingLogger();
        YamlConfiguration config = yaml("""
                instruments:
                  - piano
                """);

        assertTrue(ConfigLoader.loadInstruments(config, capturing.logger).isEmpty());
        assertEquals(1, capturing.messages.size());
        assertTrue(capturing.messages.get(0).contains("必须是"));
    }

    @Test
    void malformedConfigFileLogsErrorAndReturnsEmptyConfig() throws Exception {
        Path file = tempDir.resolve("config.yml");
        Files.writeString(file, "instruments: [unclosed");
        CapturingLogger capturing = new CapturingLogger();

        YamlConfiguration config = ConfigLoader.readConfigFile(file.toFile(), capturing.logger);

        assertTrue(config.getKeys(false).isEmpty());
        assertTrue(capturing.messages.stream().anyMatch(m -> m.contains("无法读取配置文件")));
    }

    private static YamlConfiguration yaml(String content) throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(content);
        return config;
    }

    private static final class CapturingLogger {
        final List<String> messages = new ArrayList<>();
        final Logger logger;

        CapturingLogger() {
            logger = Logger.getAnonymousLogger();
            logger.setUseParentHandlers(false);
            logger.setLevel(Level.ALL);
            logger.addHandler(new Handler() {
                @Override
                public void publish(LogRecord record) {
                    messages.add(record.getMessage());
                }

                @Override
                public void flush() {
                }

                @Override
                public void close() {
                }
            });
        }
    }
}
