package io.github.broken_dog.notetone;

import io.github.broken_dog.notetone.config.ConfigLoader;
import io.github.broken_dog.notetone.config.InstrumentConfig;
import io.github.broken_dog.notetone.instrument.InstrumentRegistry;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.nio.file.Path;
import java.util.List;

public final class NoteTone extends JavaPlugin {

    private InstrumentRegistry registry = InstrumentRegistry.empty();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        reloadRegistry();
        getLogger().info("已加载 " + registry.instruments().size() + " 个音色、"
                + registry.mappedBlockCount() + " 个方块映射");
    }

    public InstrumentRegistry registry() {
        return registry;
    }

    private void reloadRegistry() {
        File configFile = new File(getDataFolder(), "config.yml");
        YamlConfiguration config = ConfigLoader.readConfigFile(configFile, getLogger());
        List<InstrumentConfig> configs = ConfigLoader.loadInstruments(config, getLogger());
        Path instrumentsDirectory = getDataFolder().toPath().resolve("instruments");
        registry = InstrumentRegistry.load(instrumentsDirectory, configs, getLogger());
    }
}
