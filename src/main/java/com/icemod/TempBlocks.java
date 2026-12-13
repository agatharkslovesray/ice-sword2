package com.icemod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Places ice that disappears again after a while (the original blocks are put back),
 * and runs small scheduled tasks so effects can spread out over several ticks.
 */
@Mod.EventBusSubscriber(modid = IceMod.MODID)
public class TempBlocks {

    public interface Task {
        /** @return true when the task is finished */
        boolean tick();
    }

    private record Key(ResourceKey<Level> dim, long pos) {}

    private record Entry(ServerLevel level, BlockPos pos, BlockState original, BlockState placed, long expire) {}

    private static final Map<Key, Entry> ENTRIES = new HashMap<>();
    private static final List<Task> TASKS = new ArrayList<>();

    public static void schedule(Task task) {
        TASKS.add(task);
    }

    public static boolean place(ServerLevel level, BlockPos pos, BlockState state, int life) {
        Key key = new Key(level.dimension(), pos.asLong());
        if (ENTRIES.containsKey(key)) return false;
        if (!level.isLoaded(pos)) return false;
        BlockState current = level.getBlockState(pos);
        if (!canReplace(current)) return false;
        level.setBlock(pos, state, 2);
        ENTRIES.put(key, new Entry(level, pos.immutable(), current, state, level.getGameTime() + life));
        return true;
    }

    private static boolean canReplace(BlockState s) {
        if (s.hasBlockEntity()) return false;
        if (s.isAir() || s.canBeReplaced()) return true;
        return s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(BlockTags.BASE_STONE_OVERWORLD)
                || s.is(Blocks.GRAVEL) || s.is(Blocks.SNOW_BLOCK);
    }

    private static void restore(Entry e) {
        BlockState now = e.level().getBlockState(e.pos());
        if (now.getBlock() == e.placed().getBlock()) {
            e.level().setBlock(e.pos(), e.original(), 3);
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;

        for (int i = 0; i < TASKS.size(); ) {
            if (TASKS.get(i).tick()) {
                TASKS.remove(i);
            } else {
                i++;
            }
        }

        if (ENTRIES.isEmpty()) return;
        Iterator<Entry> it = ENTRIES.values().iterator();
        while (it.hasNext()) {
            Entry e = it.next();
            if (e.level().getGameTime() >= e.expire()) {
                restore(e);
                it.remove();
            }
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        for (Entry e : ENTRIES.values()) {
            restore(e);
        }
        ENTRIES.clear();
        TASKS.clear();
    }
}
