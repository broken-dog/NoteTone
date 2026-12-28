package io.github.broken_dog.notetone;

import io.github.broken_dog.notetone.config.ConfigLoader;
import io.github.broken_dog.notetone.config.InstrumentConfig;
import io.github.broken_dog.notetone.config.ResourcePackSettings;
import io.github.broken_dog.notetone.instrument.InstrumentRegistry;
import io.github.broken_dog.notetone.pack.PackArtifact;
import io.github.broken_dog.notetone.pack.ResourcePackBuilder;
import io.github.broken_dog.notetone.pack.ResourcePackService;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 运行时状态与操作：持有当前音色注册表、资源包和配置加载结果，供命令与重载/重建流程使用。
 */
public final class NoteToneRuntime {

    private final Path configFile;
    private final Path instrumentsDirectory;
    private final Logger logger;
    private final ResourcePackBuilder packBuilder;
    private final ResourcePackService packService;

    private volatile InstrumentRegistry registry;
    private volatile List<InstrumentConfig> instrumentConfigs = List.of();
    private volatile PackArtifact currentArtifact;

    public NoteToneRuntime(Path dataFolder, String serverIp, Logger logger) {
        this.configFile = dataFolder.resolve("config.yml");
        this.instrumentsDirectory = dataFolder.resolve("instruments");
        this.logger = logger;
        this.packBuilder = new ResourcePackBuilder(dataFolder);

        Optional<YamlConfiguration> config = ConfigLoader.readConfigFile(configFile.toFile(), logger);
        ResourcePackSettings packSettings = config.map(yaml -> ConfigLoader.loadResourcePack(yaml, logger))
                .orElseGet(ConfigLoader::disabledResourcePack);
        this.instrumentConfigs = config.map(yaml -> ConfigLoader.loadInstruments(yaml, logger)).orElseGet(List::of);
        boolean ready = prepareInstrumentsDirectory();
        this.registry = ready ? InstrumentRegistry.load(instrumentsDirectory, instrumentConfigs, logger)
                : InstrumentRegistry.empty();
        logRegistrySummary(registry);

        this.packService = new ResourcePackService(packSettings, packBuilder.zipFile(), serverIp, logger);
        packService.start();

        if (!ready) {
            return;
        }
        this.currentArtifact = tryBuildPack(registry, "生成资源包失败");
        if (currentArtifact != null) {
            packService.publish(currentArtifact);
        }
    }

    public InstrumentRegistry registry() {
        return registry;
    }

    public ResourcePackService packService() {
        return packService;
    }

    public PackArtifact currentArtifact() {
        return currentArtifact;
    }

    public String packUrl() {
        return packService.packUrl();
    }

    public void shutdown() {
        packService.stop();
    }

    /**
     * 重新读取 config.yml、音色目录和资源包设置；资源包重建成功后才替换当前状态。
     */
    public OperationResult reload() {
        Optional<YamlConfiguration> loaded = ConfigLoader.readConfigFile(configFile.toFile(), logger);
        if (loaded.isEmpty()) {
            return new OperationResult(false, "读取 config.yml 失败，已保留当前配置");
        }
        YamlConfiguration config = loaded.get();
        ResourcePackSettings newSettings = ConfigLoader.loadResourcePack(config, logger);
        List<InstrumentConfig> newInstrumentConfigs = ConfigLoader.loadInstruments(config, logger);
        if (!prepareInstrumentsDirectory()) {
            return new OperationResult(false, "音色目录不可用，已保留当前状态");
        }
        InstrumentRegistry newRegistry = InstrumentRegistry.load(instrumentsDirectory, newInstrumentConfigs, logger);

        PackArtifact newArtifact;
        try {
            newArtifact = packBuilder.build(newRegistry.instruments());
        } catch (IOException e) {
            logger.log(Level.SEVERE, "重新生成资源包失败", e);
            return new OperationResult(false, "重新生成资源包失败，已保留当前状态");
        }
        logArtifact(newArtifact);

        registry = newRegistry;
        instrumentConfigs = newInstrumentConfigs;
        currentArtifact = newArtifact;
        packService.reconfigure(newSettings);
        packService.publish(newArtifact);
        logRegistrySummary(newRegistry);

        return new OperationResult(true, "配置和音色已重新加载，资源包已重新生成（" + newArtifact.soundCount()
                + " 个声音事件，SHA-1 " + newArtifact.sha1() + "）");
    }

    /**
     * 按当前配置重新扫描音频目录并重建资源包，不重新读取 config.yml。
     */
    public OperationResult rebuildPack() {
        if (!prepareInstrumentsDirectory()) {
            return new OperationResult(false, "音色目录不可用，已保留当前状态");
        }
        InstrumentRegistry newRegistry = InstrumentRegistry.load(instrumentsDirectory, instrumentConfigs, logger);
        PackArtifact newArtifact;
        try {
            newArtifact = packBuilder.build(newRegistry.instruments());
        } catch (IOException e) {
            logger.log(Level.SEVERE, "重新生成资源包失败", e);
            return new OperationResult(false, "重新生成资源包失败，已保留当前状态");
        }
        logArtifact(newArtifact);

        registry = newRegistry;
        currentArtifact = newArtifact;
        packService.publish(newArtifact);

        return new OperationResult(true, "资源包已生成（" + newArtifact.soundCount() + " 个声音事件，SHA-1 "
                + newArtifact.sha1() + "）");
    }

    private boolean prepareInstrumentsDirectory() {
        try {
            if (!Files.isDirectory(instrumentsDirectory)) {
                Files.createDirectories(instrumentsDirectory);
                logger.info("已创建音色目录 " + instrumentsDirectory + "，请按 config.yml 中的示例添加音色");
            }
            // 按已知文件名读取采样，Unix 下只需能进入目录，不要求列出目录或写入。
            if (File.separatorChar == '/' && !Files.isExecutable(instrumentsDirectory)) {
                logger.warning("无法进入音色目录 " + instrumentsDirectory + "，请检查服务端运行用户的目录执行权限");
                return false;
            }
            return true;
        } catch (FileAlreadyExistsException e) {
            logger.warning("音色目录路径已被其他文件占用，请检查 " + instrumentsDirectory);
        } catch (IOException | SecurityException e) {
            logger.warning("无法创建或访问音色目录 " + instrumentsDirectory + "，请检查父目录权限和文件系统：" + e);
        }
        return false;
    }

    private PackArtifact tryBuildPack(InstrumentRegistry registry, String failureMessage) {
        try {
            PackArtifact artifact = packBuilder.build(registry.instruments());
            logArtifact(artifact);
            return artifact;
        } catch (IOException e) {
            logger.log(Level.SEVERE, failureMessage, e);
            return null;
        }
    }

    private void logArtifact(PackArtifact artifact) {
        logger.info("已生成资源包：" + artifact.zipFile() + "（" + artifact.soundCount()
                + " 个声音事件，SHA-1 " + artifact.sha1() + "）");
    }

    private void logRegistrySummary(InstrumentRegistry registry) {
        logger.info("已加载 " + registry.instruments().size() + " 个音色、"
                + registry.mappedBlockCount() + " 个方块映射");
    }

    public record OperationResult(boolean success, String message) {
    }
}
