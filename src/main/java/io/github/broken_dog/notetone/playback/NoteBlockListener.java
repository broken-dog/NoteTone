package io.github.broken_dog.notetone.playback;

import io.github.broken_dog.notetone.instrument.Instrument;
import io.github.broken_dog.notetone.instrument.InstrumentRegistry;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.NotePlayEvent;

import java.util.EnumSet;
import java.util.Set;
import java.util.function.Supplier;

public final class NoteBlockListener implements Listener {

    /** 原版中音符盒上方的头颅会覆盖方块音色，这些情况保留原版行为。 */
    private static final Set<Material> HEAD_BLOCKS = EnumSet.of(
            Material.PLAYER_HEAD,
            Material.SKELETON_SKULL,
            Material.WITHER_SKELETON_SKULL,
            Material.ZOMBIE_HEAD,
            Material.CREEPER_HEAD,
            Material.PIGLIN_HEAD,
            Material.DRAGON_HEAD
    );

    private final Supplier<InstrumentRegistry> registry;

    public NoteBlockListener(Supplier<InstrumentRegistry> registry) {
        this.registry = registry;
    }

    @EventHandler(ignoreCancelled = true)
    public void onNotePlay(NotePlayEvent event) {
        Block noteBlock = event.getBlock();
        if (hasHeadAbove(noteBlock)) {
            return;
        }

        Instrument instrument = registry.get().instrumentFor(noteBlock.getRelative(BlockFace.DOWN).getType());
        if (instrument == null) {
            return;
        }

        int note = event.getNote().getId();
        if (!instrument.isNoteAvailable(note)) {
            return;
        }

        event.setCancelled(true);

        World world = noteBlock.getWorld();
        Location soundPosition = noteBlock.getLocation().add(0.5, 0.5, 0.5);
        // 包络音量固定为 3.0、音高固定为 1.0：不自动变调，衰减距离与原版音符盒一致。
        world.playSound(soundPosition, instrument.soundEventKey(note), SoundCategory.RECORDS,
                Instrument.PLAYBACK_VOLUME, 1.0F);
        spawnNoteParticle(world, noteBlock, note);
    }

    private static boolean hasHeadAbove(Block noteBlock) {
        return HEAD_BLOCKS.contains(noteBlock.getRelative(BlockFace.UP).getType());
    }

    private static void spawnNoteParticle(World world, Block noteBlock, int note) {
        // 取消原版事件会连同原版粒子一起取消，这里按原版参数补发。
        world.spawnParticle(Particle.NOTE,
                noteBlock.getX() + 0.5, noteBlock.getY() + 1.2, noteBlock.getZ() + 0.5,
                0, note / 24.0, 0.0, 0.0, 1.0);
    }
}
