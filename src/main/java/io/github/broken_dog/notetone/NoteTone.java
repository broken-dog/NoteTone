package io.github.broken_dog.notetone;

import io.github.broken_dog.notetone.config.ConfigLoader;
import io.github.broken_dog.notetone.config.InstrumentConfig;
import io.github.broken_dog.notetone.config.ResourcePackSettings;
import io.github.broken_dog.notetone.instrument.InstrumentRegistry;
import io.github.broken_dog.notetone.instrument.InstrumentRegistryStore;
import io.github.broken_dog.notetone.pack.PackArtifact;
import io.github.broken_dog.notetone.pack.ResourcePackBuilder;
import io.github.broken_dog.notetone.pack.ResourcePackService;
import io.github.broken_dog.notetone.playback.NoteBlockListener;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.logging.Level;

public final class NoteTone extends JavaPlugin {

    private ResourcePackService resourcePackService;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        YamlConfiguration config = ConfigLoader.readConfigFile(
                new File(getDataFolder(), "config.yml"), getLogger());
        ResourcePackSettings packSettings = ConfigLoader.loadResourcePack(config, getLogger());

        InstrumentRegistryStore registryStore = new InstrumentRegistryStore();
        loadRegistry(registryStore, config);

        ResourcePackBuilder packBuilder = new ResourcePackBuilder(getDataFolder().toPath());
        PackArtifact artifact = buildPack(packBuilder, registryStore.get());

        resourcePackService = new ResourcePackService(
                packSettings, packBuilder.zipFile(), getServer().getIp(), getLogger());
        resourcePackService.start();
        resourcePackService.publish(artifact);

        PluginManager pluginManager = getServer().getPluginManager();
        pluginManager.registerEvents(new NoteBlockListener(registryStore), this);
        pluginManager.registerEvents(resourcePackService, this);
    }

    @Override
    public void onDisable() {
        if (resourcePackService != null) {
            resourcePackService.stop();
            resourcePackService = null;
        }
    }

    private void loadRegistry(InstrumentRegistryStore registryStore, YamlConfiguration config) {
        List<InstrumentConfig> configs = ConfigLoader.loadInstruments(config, getLogger());
        Path instrumentsDirectory = getDataFolder().toPath().resolve("instruments");
        InstrumentRegistry registry = InstrumentRegistry.load(instrumentsDirectory, configs, getLogger());
        registryStore.replace(registry);
        getLogger().info("已加载 " + registry.instruments().size() + " 个音色、"
                + registry.mappedBlockCount() + " 个方块映射");
    }

    private PackArtifact buildPack(ResourcePackBuilder packBuilder, InstrumentRegistry registry) {
        try {
            PackArtifact artifact = packBuilder.build(registry.instruments());
            getLogger().info("已生成资源包：" + artifact.zipFile() + "（" + artifact.soundCount()
                    + " 个声音事件，SHA-1 " + artifact.sha1() + "）");
            return artifact;
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "生成资源包失败", e);
            return null;
        }
    }
}
