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
 * 资源包下发：玩家进服时发送；资源包重新生成且哈希变化时向在线玩家重发。
 * 固定 UUID 让客户端把新包当作同一资源包的更新，客户端不受影响的其它资源包保持原样。
 */
public final class ResourcePackService implements Listener {

    private static final UUID PACK_ID = UUID.fromString("7a1c9e3d-5b62-4f4a-9d8e-6c2b1a0f3e57");

    private final Path zipFile;
    private final String serverIp;
    private final Logger logger;
    private final ResourcePackCallback callback = this::onPackStatus;

    private ResourcePackSettings settings;
    private ResourcePackHost host;

    private volatile PackArtifact currentArtifact;
    private volatile String lastPushedSha1;

    public ResourcePackService(ResourcePackSettings settings, Path zipFile, String serverIp, Logger logger) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.zipFile = zipFile;
        this.serverIp = serverIp;
        this.logger = logger;
    }

    public void start() {
        if (host == null) {
            host = new ResourcePackHost(settings, serverIp, zipFile, logger);
        }
        host.start();
    }

    public void stop() {
        if (host != null) {
            host.stop();
            host = null;
        }
    }

    public String packUrl() {
        return host == null ? null : host.packUrl();
    }

    public boolean isHttpRunning() {
        return host != null && host.isHttpRunning();
    }

    /** 应用新配置；托管设置未变时尝试恢复应启动但未运行的服务。 */
    public void reconfigure(ResourcePackSettings newSettings) {
        Objects.requireNonNull(newSettings, "newSettings");
        boolean hostingChanged = !sameHosting(settings, newSettings);
        settings = newSettings;
        if (hostingChanged) {
            stop();
        }
        if (host == null || (host.shouldStartHttp() && !host.isHttpRunning())) {
            start();
            // 托管设置变化或服务恢复后，允许重新下发相同内容的资源包
            lastPushedSha1 = null;
        }
    }

    /**
     * 资源包生成或重新生成后调用。哈希未变化时不重复下发。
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
            logger.warning("资源包地址无效，无法下发: " + url);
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

    private static boolean sameHosting(ResourcePackSettings a, ResourcePackSettings b) {
        return a.httpMode() == b.httpMode()
                && Objects.equals(a.publicUrl(), b.publicUrl())
                && Objects.equals(a.bindAddress(), b.bindAddress())
                && a.port() == b.port()
                && Objects.equals(a.path(), b.path())
                && Objects.equals(a.advertisedHost(), b.advertisedHost());
    }
}
