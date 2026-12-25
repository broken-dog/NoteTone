package io.github.broken_dog.notetone;

import io.github.broken_dog.notetone.config.ConfigLoader;
import io.github.broken_dog.notetone.config.InstrumentConfig;
import io.github.broken_dog.notetone.instrument.InstrumentRegistry;
import io.github.broken_dog.notetone.instrument.InstrumentRegistryStore;
import io.github.broken_dog.notetone.pack.PackArtifact;
import io.github.broken_dog.notetone.pack.ResourcePackBuilder;
import io.github.broken_dog.notetone.playback.NoteBlockListener;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.logging.Level;

public final class NoteTone extends JavaPlugin {

    @Override
    public void onEnable() {
        saveDefaultConfig();

        InstrumentRegistryStore registryStore = new InstrumentRegistryStore();
        loadRegistry(registryStore);

        ResourcePackBuilder packBuilder = new ResourcePackBuilder(getDataFolder().toPath());
        buildPack(packBuilder, registryStore.get());

        getServer().getPluginManager().registerEvents(new NoteBlockListener(registryStore), this);
    }

    private void loadRegistry(InstrumentRegistryStore registryStore) {
        File configFile = new File(getDataFolder(), "config.yml");
        YamlConfiguration config = ConfigLoader.readConfigFile(configFile, getLogger());
        List<InstrumentConfig> configs = ConfigLoader.loadInstruments(config, getLogger());
        Path instrumentsDirectory = getDataFolder().toPath().resolve("instruments");
        InstrumentRegistry registry = InstrumentRegistry.load(instrumentsDirectory, configs, getLogger());
        registryStore.replace(registry);
        getLogger().info("已加载 " + registry.instruments().size() + " 个音色、"
                + registry.mappedBlockCount() + " 个方块映射");
    }

    private void buildPack(ResourcePackBuilder packBuilder, InstrumentRegistry registry) {
        try {
            PackArtifact artifact = packBuilder.build(registry.instruments());
            getLogger().info("已生成资源包：" + artifact.zipFile() + "（" + artifact.soundCount()
                    + " 个声音事件，SHA-1 " + artifact.sha1() + "）");
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "生成资源包失败", e);
        }
    }
}
