package io.github.broken_dog.notetone.config;

import io.github.broken_dog.notetone.TestLog;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigLoaderTest {

    @TempDir
    Path tempDir;

    @Test
    void loadsInstrumentsWithVolumeDefaultingSilentlyToOne() throws Exception {
        TestLog log = new TestLog();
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

        List<InstrumentConfig> instruments = ConfigLoader.loadInstruments(config, log.logger);

        assertEquals(2, instruments.size());
        assertEquals("piano", instruments.get(0).name());
        assertEquals(List.of("DIAMOND_BLOCK", "minecraft:gold_block"), instruments.get(0).blocks());
        assertEquals(1.0F, instruments.get(0).volume());
        assertEquals(0.8F, instruments.get(1).volume());
        assertTrue(log.messages.isEmpty(), "未配置 volume 时不应有警告: " + log.messages);
    }

    @Test
    void warnsAndFallsBackForInvalidVolumeAndSkipsInvalidNames() throws Exception {
        TestLog log = new TestLog();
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

        List<InstrumentConfig> instruments = ConfigLoader.loadInstruments(config, log.logger);

        assertEquals(List.of("quiet", "loud", "text", "missing_blocks"),
                instruments.stream().map(InstrumentConfig::name).toList());
        for (InstrumentConfig instrument : instruments) {
            assertEquals(1.0F, instrument.volume());
        }
        assertTrue(instruments.get(3).blocks().isEmpty());
        assertTrue(log.messages.stream().anyMatch(m -> m.contains("音色名 \"Piano\" 非法")));
        assertEquals(3, log.messages.stream()
                .filter(m -> m.contains("volume") && m.contains("默认值 1.0")).count());
        assertTrue(log.messages.stream().anyMatch(m -> m.contains("未配置 blocks")));
    }

    @Test
    void returnsEmptyWhenInstrumentsIsNotAMapping() throws Exception {
        TestLog log = new TestLog();
        YamlConfiguration config = yaml("""
                instruments:
                  - piano
                """);

        assertTrue(ConfigLoader.loadInstruments(config, log.logger).isEmpty());
        assertEquals(1, log.messages.size());
        assertTrue(log.messages.get(0).contains("必须是"));
    }

    @Test
    void malformedConfigFileLogsErrorAndReturnsEmptyConfig() throws Exception {
        Path file = tempDir.resolve("config.yml");
        Files.writeString(file, "instruments: [unclosed");
        TestLog log = new TestLog();

        assertTrue(ConfigLoader.readConfigFile(file.toFile(), log.logger).isEmpty());
        assertTrue(log.messages.stream().anyMatch(m -> m.contains("无法读取配置文件")));
    }

    @Test
    void resourcePackDefaultsWhenSectionIsMissing() throws Exception {
        TestLog log = new TestLog();

        ResourcePackSettings settings = ConfigLoader.loadResourcePack(yaml("instruments: {}"), log.logger);

        assertFalse(settings.required());
        assertEquals("NoteTone 音色资源包", settings.prompt());
        assertEquals("", settings.publicUrl());
        assertEquals("0.0.0.0", settings.bindAddress());
        assertEquals(8123, settings.port());
        assertEquals("/notetone/notetone-resourcepack.zip", settings.path());
        assertEquals("", settings.advertisedHost());
        assertTrue(log.messages.isEmpty());
    }

    @Test
    void resourcePackParsesConfiguredValues() throws Exception {
        TestLog log = new TestLog();

        ResourcePackSettings settings = ConfigLoader.loadResourcePack(yaml("""
                resource-pack:
                  required: true
                  prompt: "加入资源包"
                  public-url: https://packs.example.com/notetone.zip
                  bind-address: 127.0.0.1
                  port: 9000
                  path: /packs/notetone.zip
                  advertised-host: packs.example.com
                """), log.logger);

        assertTrue(settings.required());
        assertEquals("加入资源包", settings.prompt());
        assertEquals("https://packs.example.com/notetone.zip", settings.publicUrl());
        assertEquals("127.0.0.1", settings.bindAddress());
        assertEquals(9000, settings.port());
        assertEquals("/packs/notetone.zip", settings.path());
        assertEquals("packs.example.com", settings.advertisedHost());
        assertTrue(log.messages.isEmpty());
    }

    @Test
    void resourcePackFallsBackOnInvalidValues() throws Exception {
        TestLog log = new TestLog();

        ResourcePackSettings settings = ConfigLoader.loadResourcePack(yaml("""
                resource-pack:
                  required: yes-please
                  prompt: 123
                  public-url: ftp://packs.example.com/notetone.zip
                  bind-address: ""
                  port: 70000
                  path: not-leading-slash
                  advertised-host: bad/host
                """), log.logger);

        assertFalse(settings.required());
        assertEquals("NoteTone 音色资源包", settings.prompt());
        assertEquals("", settings.publicUrl());
        assertEquals("0.0.0.0", settings.bindAddress());
        assertEquals(8123, settings.port());
        assertEquals("/notetone/notetone-resourcepack.zip", settings.path());
        assertEquals("", settings.advertisedHost());
        assertFalse(settings.shouldStartHttp());
        assertEquals(7, log.messages.size(), "无效配置项应各自产生一条警告: " + log.messages);
    }

    @Test
    void httpModesControlHostingIndependentlyOfPublicUrl() throws Exception {
        TestLog log = new TestLog();
        YamlConfiguration config = yaml("resource-pack: {http-enabled: auto}");
        assertTrue(ConfigLoader.loadResourcePack(config, log.logger).shouldStartHttp());
        String url = "https://packs.example.com:8443/pack.zip?version=2";
        config.set("resource-pack.public-url", url);
        assertFalse(ConfigLoader.loadResourcePack(config, log.logger).shouldStartHttp());
        config.set("resource-pack.http-enabled", true);
        assertTrue(ConfigLoader.loadResourcePack(config, log.logger).shouldStartHttp());
        config.set("resource-pack.http-enabled", false);
        ResourcePackSettings external = ConfigLoader.loadResourcePack(config, log.logger);
        assertFalse(external.shouldStartHttp());
        assertEquals(url, external.publicUrl());
        config.set("resource-pack.public-url", "");
        assertFalse(ConfigLoader.loadResourcePack(config, log.logger).shouldStartHttp());
        assertTrue(log.messages.isEmpty());

        config.set("resource-pack.http-enabled", "invalid");
        assertFalse(ConfigLoader.loadResourcePack(config, log.logger).shouldStartHttp());
        assertTrue(log.messages.getFirst().contains("http-enabled"));
    }

    @Test
    void invalidPublicUrlDisablesHostingAndDistribution() throws Exception {
        YamlConfiguration config = yaml("resource-pack: {http-enabled: true}");
        for (Object invalid : List.of(123, "relative.zip", "https://", "http://host:0/a",
                "https://host:65536/a", "http://host:/a", "http://bad host/a")) {
            TestLog log = new TestLog();
            config.set("resource-pack.public-url", invalid);
            ResourcePackSettings settings = ConfigLoader.loadResourcePack(config, log.logger);
            assertFalse(settings.shouldStartHttp());
            assertEquals("", settings.publicUrl());
            assertTrue(log.messages.getFirst().contains("public-url"));
        }
    }

    private static YamlConfiguration yaml(String content) throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(content);
        return config;
    }
}
