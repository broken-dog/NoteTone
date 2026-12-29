package io.github.broken_dog.notetone;

import io.github.broken_dog.notetone.command.NotetoneCommand;
import io.github.broken_dog.notetone.playback.NoteBlockListener;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

public final class NoteTone extends JavaPlugin {

    private NoteToneRuntime runtime;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        var scheduler = getServer().getScheduler();
        runtime = new NoteToneRuntime(getDataFolder().toPath(), getServer().getIp(), getLogger(),
                task -> scheduler.runTaskAsynchronously(this, task),
                task -> scheduler.runTask(this, task));

        PluginManager pluginManager = getServer().getPluginManager();
        pluginManager.registerEvents(new NoteBlockListener(runtime::registry), this);
        pluginManager.registerEvents(runtime.packService(), this);

        PluginCommand command = getCommand("notetone");
        if (command != null) {
            NotetoneCommand executor = new NotetoneCommand(runtime, getPluginMeta().getVersion());
            command.setExecutor(executor);
            command.setTabCompleter(executor);
        } else {
            getLogger().warning("plugin.yml 中未找到 notetone 命令");
        }
    }

    @Override
    public void onDisable() {
        if (runtime != null) {
            runtime.shutdown();
            runtime = null;
        }
    }
}
