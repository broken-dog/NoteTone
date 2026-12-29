package io.github.broken_dog.notetone.command;

import io.github.broken_dog.notetone.NoteToneRuntime;
import io.github.broken_dog.notetone.instrument.Instrument;
import io.github.broken_dog.notetone.instrument.InstrumentRegistry;
import io.github.broken_dog.notetone.pack.PackArtifact;
import io.github.broken_dog.notetone.pack.ResourcePackService.HttpStatus;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.SoundCategory;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

public final class NotetoneCommand implements CommandExecutor, TabCompleter {

    public static final String PERMISSION = "notetone.admin";

    private static final List<String> SUBCOMMANDS = List.of("reload", "list", "test", "pack", "info");
    private static final List<String> NOTE_OPTIONS = buildNoteOptions();

    private final NoteToneRuntime runtime;
    private final String pluginVersion;

    public NotetoneCommand(NoteToneRuntime runtime, String pluginVersion) {
        this.runtime = runtime;
        this.pluginVersion = pluginVersion;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission(PERMISSION)) {
            sender.sendMessage(Component.text("你没有权限使用该命令。", NamedTextColor.RED));
            return true;
        }
        if (args.length == 0) {
            sendUsage(sender, label);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "reload" -> handleReload(sender);
            case "list" -> handleList(sender);
            case "test" -> handleTest(sender, args, label);
            case "pack" -> handlePack(sender, args, label);
            case "info" -> handleInfo(sender);
            default -> {
                sender.sendMessage(Component.text("未知子命令。", NamedTextColor.RED));
                sendUsage(sender, label);
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission(PERMISSION)) {
            return List.of();
        }
        if (args.length == 1) {
            return filter(SUBCOMMANDS, args[0]);
        }
        String subcommand = args[0].toLowerCase(Locale.ROOT);
        if ("pack".equals(subcommand) && args.length == 2) {
            return filter(List.of("build"), args[1]);
        }
        if ("test".equals(subcommand)) {
            if (args.length == 2) {
                return filter(runtime.registry().instruments().stream().map(Instrument::name).toList(), args[1]);
            }
            if (args.length == 3) {
                return filter(NOTE_OPTIONS, args[2]);
            }
        }
        return List.of();
    }

    private void handleReload(CommandSender sender) {
        reportBuild(sender, runtime.reload(), "正在重新加载配置并构建资源包……");
    }

    private void handlePack(CommandSender sender, String[] args, String label) {
        if (args.length >= 2 && "build".equalsIgnoreCase(args[1])) {
            reportBuild(sender, runtime.rebuildPack(), "正在构建资源包……");
            return;
        }
        sender.sendMessage(Component.text("用法: /" + label + " pack build", NamedTextColor.RED));
    }

    private void handleList(CommandSender sender) {
        InstrumentRegistry registry = runtime.registry();
        if (registry.instruments().isEmpty()) {
            sender.sendMessage(Component.text("当前没有配置任何音色。", NamedTextColor.GRAY));
            return;
        }
        for (Instrument instrument : registry.instruments()) {
            List<Material> blocks = registry.blocksFor(instrument);
            String blockNames = blocks.isEmpty()
                    ? "（无）"
                    : blocks.stream().map(Material::name).collect(Collectors.joining(", "));
            sender.sendMessage(Component.text("- " + instrument.name()
                    + "（音量 " + Float.toString(instrument.volume())
                    + "，音频 " + instrument.availableNoteCount() + "/" + Instrument.NOTE_COUNT
                    + "，方块: " + blockNames + "）", NamedTextColor.GRAY));
        }
    }

    private void handleTest(CommandSender sender, String[] args, String label) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("只有玩家可以执行试听。", NamedTextColor.RED));
            return;
        }
        if (args.length != 3) {
            sender.sendMessage(Component.text("用法: /" + label + " test <音色> <音高>", NamedTextColor.RED));
            return;
        }
        String instrumentName = args[1];
        int note;
        try {
            note = Integer.parseInt(args[2]);
        } catch (NumberFormatException e) {
            sender.sendMessage(Component.text("音高必须是 0~24 的整数。", NamedTextColor.RED));
            return;
        }
        if (!Instrument.isValidNote(note)) {
            sender.sendMessage(Component.text("音高必须在 0~24 之间。", NamedTextColor.RED));
            return;
        }
        Instrument instrument = runtime.registry().get(instrumentName);
        if (instrument == null) {
            sender.sendMessage(Component.text("音色 \"" + instrumentName + "\" 不存在。", NamedTextColor.RED));
            return;
        }
        if (!instrument.isNoteAvailable(note)) {
            sender.sendMessage(Component.text("音色 \"" + instrumentName + "\" 的音高 " + note + " 音频不可用。",
                    NamedTextColor.RED));
            return;
        }
        player.playSound(player.getLocation(), instrument.soundEventKey(note), SoundCategory.RECORDS,
                Instrument.PLAYBACK_VOLUME, 1.0F);
        sender.sendMessage(Component.text("已试听 音色 " + instrumentName + "，音高 " + note + "。", NamedTextColor.GREEN));
    }

    private void handleInfo(CommandSender sender) {
        InstrumentRegistry registry = runtime.registry();
        int count = registry.instruments().size();
        int available = registry.instruments().stream().mapToInt(Instrument::availableNoteCount).sum();
        PackArtifact artifact = runtime.currentArtifact();
        String url = runtime.packUrl();

        sender.sendMessage(Component.text("NoteTone " + pluginVersion, NamedTextColor.GREEN));
        sender.sendMessage(Component.text("音色: " + count + " 个，方块映射: " + registry.mappedBlockCount()
                + " 个，可用采样: " + available + "/" + count * Instrument.NOTE_COUNT, NamedTextColor.GRAY));
        sender.sendMessage(Component.text("构建状态: " + (runtime.isBuilding() ? "构建中" : "空闲"), NamedTextColor.GRAY));
        if (artifact == null) {
            sender.sendMessage(Component.text("当前资源包: 尚未生成", NamedTextColor.GRAY));
        } else {
            sender.sendMessage(Component.text("当前资源包: " + formatSize(artifact.sizeBytes())
                    + "，" + artifact.soundCount() + " 个声音事件", NamedTextColor.GRAY));
            sender.sendMessage(Component.text("SHA-1: " + artifact.sha1(), NamedTextColor.GRAY));
        }
        HttpStatus http = runtime.packService().httpStatus();
        Component httpMessage = switch (http) {
            case DISABLED -> Component.text("内置 HTTP: 未启用", NamedTextColor.GRAY);
            case RUNNING -> Component.text("内置 HTTP: 运行中", NamedTextColor.GREEN);
            case START_FAILED -> Component.text("内置 HTTP: 启动失败", NamedTextColor.RED);
        };
        sender.sendMessage(httpMessage);
        sender.sendMessage(Component.text("下载地址: " + (url == null ? "不可用" : url), NamedTextColor.GRAY));
        if (artifact == null) {
            sender.sendMessage(Component.text("暂不下发资源包（尚未生成）", NamedTextColor.GRAY));
        } else if (artifact.soundCount() == 0) {
            sender.sendMessage(Component.text("暂不下发资源包（没有可用采样）", NamedTextColor.GRAY));
        } else if (http == HttpStatus.START_FAILED) {
            sender.sendMessage(Component.text("暂不下发资源包（内置 HTTP 启动失败）", NamedTextColor.RED));
        } else if (url == null) {
            sender.sendMessage(Component.text("暂不下发资源包（没有可用下载地址）", NamedTextColor.GRAY));
        }
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return String.format(Locale.ROOT, "%.1f KiB", bytes / 1024.0);
        }
        return String.format(Locale.ROOT, "%.2f MiB", bytes / (1024.0 * 1024));
    }

    private static void reportBuild(CommandSender sender, CompletableFuture<NoteToneRuntime.OperationResult> build,
                                    String progress) {
        if (!build.isDone()) {
            sender.sendMessage(Component.text(progress, NamedTextColor.GRAY));
        }
        build.thenAccept(result -> {
            if (sender instanceof Player player && !player.isOnline()) {
                return;
            }
            sender.sendMessage(Component.text(result.message(),
                    result.success() ? NamedTextColor.GREEN : NamedTextColor.RED));
        });
    }

    private static void sendUsage(CommandSender sender, String label) {
        List<Component> lines = List.of(
                Component.text("用法:", NamedTextColor.GRAY),
                Component.text("/" + label + " reload", NamedTextColor.GRAY),
                Component.text("/" + label + " list", NamedTextColor.GRAY),
                Component.text("/" + label + " test <音色> <音高>", NamedTextColor.GRAY),
                Component.text("/" + label + " pack build", NamedTextColor.GRAY),
                Component.text("/" + label + " info", NamedTextColor.GRAY)
        );
        lines.forEach(sender::sendMessage);
    }

    private static List<String> filter(List<String> candidates, String prefix) {
        String normalized = prefix.toLowerCase(Locale.ROOT);
        return candidates.stream().filter(c -> c.startsWith(normalized)).toList();
    }

    private static List<String> buildNoteOptions() {
        List<String> options = new ArrayList<>(Instrument.NOTE_COUNT);
        for (int note = Instrument.LOWEST_NOTE; note <= Instrument.HIGHEST_NOTE; note++) {
            options.add(Integer.toString(note));
        }
        return List.copyOf(options);
    }
}
