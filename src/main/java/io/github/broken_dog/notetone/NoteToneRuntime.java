package io.github.broken_dog.notetone;

import io.github.broken_dog.notetone.config.ConfigLoader;
import io.github.broken_dog.notetone.config.InstrumentConfig;
import io.github.broken_dog.notetone.config.ResourcePackSettings;
import io.github.broken_dog.notetone.instrument.InstrumentRegistry;
import io.github.broken_dog.notetone.pack.PackArtifact;
import io.github.broken_dog.notetone.pack.ResourcePackBuilder;
import io.github.broken_dog.notetone.pack.ResourcePackBuilder.PreparedPack;
import io.github.broken_dog.notetone.pack.ResourcePackService;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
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
    private final Executor worker;
    private final Executor mainThread;

    private volatile boolean closed;
    private volatile CompletableFuture<OperationResult> pending;
    private volatile InstrumentRegistry registry;
    private volatile List<InstrumentConfig> instrumentConfigs = List.of();
    private volatile PackArtifact currentArtifact;

    public NoteToneRuntime(Path dataFolder, String serverIp, Logger logger, Executor worker, Executor mainThread) {
        this.worker = worker;
        this.mainThread = mainThread;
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

    public boolean isBuilding() {
        return pending != null;
    }

    public String packUrl() {
        return packService.packUrl();
    }

    public void shutdown() {
        closed = true;
        // 主线程回调可能已入队且会被 Paper 取消。无论工作线程何时结束，都要释放临时文件。
        CompletableFuture<OperationResult> active = pending;
        if (active != null) {
            active.cancel(false);
        }
        packService.stop();
    }

    /** 主线程调用。重读配置和音色，成功提交后才应用配置。 */
    public CompletableFuture<OperationResult> reload() {
        return startBuild(true);
    }

    /** 主线程调用。按当前配置重新扫描音色，不读取 config.yml。 */
    public CompletableFuture<OperationResult> rebuildPack() {
        return startBuild(false);
    }

    private CompletableFuture<OperationResult> startBuild(boolean reload) {
        if (closed) {
            return failed("插件已停用");
        }
        if (isBuilding()) {
            return failed("资源包正在构建中，请稍后重试");
        }
        long started = System.nanoTime();
        List<InstrumentConfig> configs = instrumentConfigs;
        ResourcePackSettings settings = null;
        if (reload) {
            Optional<YamlConfiguration> loaded = ConfigLoader.readConfigFile(configFile.toFile(), logger);
            if (loaded.isEmpty()) {
                return failed("读取 config.yml 失败，已保留当前配置");
            }
            settings = ConfigLoader.loadResourcePack(loaded.get(), logger);
            configs = ConfigLoader.loadInstruments(loaded.get(), logger);
        }
        if (!prepareInstrumentsDirectory()) {
            return failed("音色目录不可用，已保留当前状态");
        }
        // 方块映射涉及 Bukkit API，先在主线程完成。工作线程只读取候选注册表。
        InstrumentRegistry candidate = InstrumentRegistry.load(instrumentsDirectory, configs, logger);
        BuildRequest request = new BuildRequest(candidate, configs, settings, started);
        CompletableFuture<PreparedPack> work;
        try {
            work = CompletableFuture.supplyAsync(() -> preparePack(candidate), worker);
        } catch (RuntimeException e) {
            logger.log(Level.SEVERE, "无法调度资源包构建", e);
            return failed("无法启动资源包构建，已保留当前状态");
        }
        CompletableFuture<OperationResult> result = work.handleAsync((prepared, failure) -> {
            if (closed) {
                throw new CancellationException();
            }
            return finishBuild(request, prepared, failure);
        }, mainThread);
        pending = result;
        // 清理回调独立于调用方持有的 future，即使调用方取消等待也不会破坏互斥。
        return result.whenComplete((ignored, error) -> {
            if (error != null) {
                work.thenAccept(this::discard);
                if (!closed) {
                    logger.log(Level.SEVERE, "无法完成资源包构建", error);
                }
            }
            pending = null;
        }).copy();
    }

    private PreparedPack preparePack(InstrumentRegistry candidate) {
        try {
            return packBuilder.prepare(candidate.instruments(), () -> closed);
        } catch (IOException e) {
            throw new CompletionException(e);
        }
    }

    private OperationResult finishBuild(BuildRequest request, PreparedPack prepared, Throwable failure) {
        if (failure != null) {
            return buildFailure(failure);
        }
        PackArtifact artifact;
        try (prepared) {
            artifact = prepared.commit();
        } catch (IOException | RuntimeException e) {
            return buildFailure(e);
        }

        registry = request.registry();
        instrumentConfigs = request.configs();
        currentArtifact = artifact;

        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - request.started());
        String summary = "（" + artifact.soundCount() + " 个声音事件，耗时 " + millis
                + " ms，SHA-1 " + artifact.sha1() + "）";
        logger.info("资源包已生成" + summary);

        try {
            if (request.settings() != null) {
                packService.reconfigure(request.settings());
                logRegistrySummary(registry);
            }
            packService.publish(artifact);
        } catch (RuntimeException e) {
            logger.log(Level.SEVERE, "资源包已生成，但应用托管配置或下发失败", e);
            return new OperationResult(false, "资源包已生成，但托管或下发失败，请查看日志");
        }
        String action = request.settings() == null ? "资源包已生成" : "配置和音色已重新加载，资源包已重新生成";
        return new OperationResult(true, action + summary);
    }

    private OperationResult buildFailure(Throwable failure) {
        logger.log(Level.SEVERE, "重新生成资源包失败", failure);
        return new OperationResult(false, "重新生成资源包失败，已保留当前状态");
    }

    private void discard(PreparedPack prepared) {
        try {
            prepared.close();
        } catch (IOException e) {
            logger.log(Level.WARNING, "无法清理临时资源包", e);
        }
    }

    private static CompletableFuture<OperationResult> failed(String message) {
        return CompletableFuture.completedFuture(new OperationResult(false, message));
    }

    private record BuildRequest(InstrumentRegistry registry, List<InstrumentConfig> configs,
                                ResourcePackSettings settings, long started) {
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
