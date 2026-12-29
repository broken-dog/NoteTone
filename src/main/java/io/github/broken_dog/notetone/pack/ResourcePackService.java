package io.github.broken_dog.notetone.pack;

import io.github.broken_dog.notetone.config.ResourcePackSettings;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.resource.ResourcePackCallback;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import net.kyori.adventure.resource.ResourcePackStatus;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.net.URI;
import java.nio.file.Path;
import java.util.Objects;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * 玩家进服时发送资源包。重新生成时，若哈希或下发地址变化，则向在线玩家重发。
 * 固定 UUID 让客户端把新包当作同一资源包的更新，客户端不受影响的其它资源包保持原样。
 */
public final class ResourcePackService implements Listener {

    public enum HttpStatus { DISABLED, RUNNING, START_FAILED }

    private static final UUID PACK_ID = UUID.fromString("7a1c9e3d-5b62-4f4a-9d8e-6c2b1a0f3e57");

    private final Path zipFile;
    private final String serverIp;
    private final Logger logger;
    private final ResourcePackCallback callback = this::onPackStatus;

    private ResourcePackSettings settings;
    private ResourcePackHost host;
    private String packUrl;
    private boolean active;

    private volatile PackArtifact currentArtifact;
    private volatile String lastPushedSha1;

    public ResourcePackService(ResourcePackSettings settings, Path zipFile, String serverIp, Logger logger) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.zipFile = zipFile;
        this.serverIp = serverIp;
        this.logger = logger;
    }

    public void start() {
        applyHosting(settings);
    }

    public void stop() {
        stopHost();
        active = false;
        packUrl = null;
        lastPushedSha1 = null;
    }

    private void stopHost() {
        if (host != null) {
            host.stop();
            host = null;
        }
    }

    public String packUrl() {
        return packUrl;
    }

    public boolean isHttpRunning() {
        return httpStatus() == HttpStatus.RUNNING;
    }

    public HttpStatus httpStatus() {
        // 只有实际需要启动时才创建 Host；绑定失败时保留实例，供下次重试。
        if (host == null) {
            return HttpStatus.DISABLED;
        }
        return host.isRunning() ? HttpStatus.RUNNING : HttpStatus.START_FAILED;
    }

    /** 应用新配置；托管设置未变时尝试恢复应启动但未运行的服务。 */
    public void reconfigure(ResourcePackSettings newSettings) {
        applyHosting(Objects.requireNonNull(newSettings, "newSettings"));
    }

    private void applyHosting(ResourcePackSettings next) {
        HttpStatus previousStatus = httpStatus();
        boolean modeChanged = settings.httpMode() != next.httpMode();
        boolean shouldRun = next.shouldStartHttp(serverIp);
        if (host != null && (!shouldRun || !settings.sameHttpBinding(next))) {
            stopHost();
        }
        settings = next;
        if (shouldRun) {
            if (host == null) {
                host = new ResourcePackHost(next.bindAddress(), next.port(), next.path(), zipFile, logger);
            }
            if (!host.isRunning()) {
                host.start();
            }
        }

        // 当内置服务是反代后端时，即使有公开地址，绑定失败也要暂停下发。
        HttpStatus status = httpStatus();
        String nextUrl = status == HttpStatus.START_FAILED ? null
                : next.resolvePackUrl(serverIp, host == null ? 0 : host.boundPort());
        boolean urlChanged = !Objects.equals(packUrl, nextUrl);
        if (urlChanged) {
            packUrl = nextUrl;
            lastPushedSha1 = null;
        }
        if (!active || urlChanged || previousStatus != status || (modeChanged && packUrl == null)) {
            logDistribution(status);
        }
        active = true;
    }

    private void logDistribution(HttpStatus status) {
        if (status == HttpStatus.START_FAILED) {
            logger.warning("内置 HTTP 启动失败，暂停资源包下发；排除故障后可执行 /notetone reload 重试");
        } else if (packUrl != null) {
            // 公开地址可能包含签名参数，避免写入日志。
            logger.info(settings.publicUrl().isEmpty() ? "资源包下发地址: " + packUrl : "使用配置的公开地址下发资源包");
        } else if (settings.httpMode() == ResourcePackSettings.HttpMode.DISABLED) {
            logger.info("内置 HTTP 已关闭且没有可用的公开地址，跳过资源包下发");
        } else {
            logger.warning("无法确定客户端可访问的资源包地址，请配置 resource-pack.public-url 或 resource-pack.advertised-host"
                    + "（或服务端 server-ip）；本次不启用资源包下发");
        }
    }

    /**
     * 资源包生成或重新生成后调用。同一下发地址下，哈希未变化时不重复下发。
     */
    public void publish(PackArtifact artifact) {
        this.currentArtifact = artifact;
        if (artifact == null || artifact.soundCount() == 0) {
            lastPushedSha1 = null;
            logger.info("当前没有可下发的自定义音色，跳过资源包下发");
            return;
        }
        if (packUrl() == null) {
            return;
        }
        if (artifact.sha1().equals(lastPushedSha1)) {
            return;
        }
        lastPushedSha1 = artifact.sha1();

        int sent = 0;
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (sendToPlayer(player, artifact)) {
                sent++;
            }
        }
        if (sent > 0) {
            logger.info("已向 " + sent + " 名在线玩家下发资源包（SHA-1 " + artifact.sha1() + "）");
        }
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        PackArtifact artifact = currentArtifact;
        if (artifact != null && artifact.soundCount() > 0) {
            sendToPlayer(event.getPlayer(), artifact);
        }
    }

    private boolean sendToPlayer(Player player, PackArtifact artifact) {
        String url = packUrl();
        if (url == null) {
            return false;
        }
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            logger.warning("资源包地址无效，无法下发，请检查资源包配置");
            return false;
        }

        ResourcePackInfo info = ResourcePackInfo.resourcePackInfo(PACK_ID, uri, artifact.sha1());
        // replace(false)：保留服务器和其他插件已下发的资源包，只叠加 NoteTone 自己的包。
        ResourcePackRequest.Builder request = ResourcePackRequest.resourcePackRequest()
                .packs(info)
                .replace(false)
                .required(settings.required())
                .callback(callback);
        if (settings.prompt() != null && !settings.prompt().isBlank()) {
            request.prompt(Component.text(settings.prompt()));
        }
        player.sendResourcePacks(request.build());
        return true;
    }

    private void onPackStatus(UUID id, ResourcePackStatus status, Audience audience) {
        if (status.intermediate()) {
            return;
        }
        String who = audience instanceof Player player ? player.getName() : audience.toString();
        if (status == ResourcePackStatus.SUCCESSFULLY_LOADED) {
            logger.info("玩家 " + who + " 已成功加载资源包");
        } else {
            logger.warning("玩家 " + who + " 的资源包未成功加载: " + status);
        }
    }
}
