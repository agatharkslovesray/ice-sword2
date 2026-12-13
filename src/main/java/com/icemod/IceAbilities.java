package com.icemod;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public class IceAbilities {

    private record Column(BlockPos pos, int height, int delay) {}

    // ---------- helpers ----------

    private static BlockState iceBlock(RandomSource r) {
        return r.nextInt(4) == 0 ? Blocks.BLUE_ICE.defaultBlockState() : Blocks.PACKED_ICE.defaultBlockState();
    }

    private static boolean canHurt(ServerPlayer caster, LivingEntity e) {
        if (e == caster || !e.isAlive() || e instanceof Player) return false;
        if (e instanceof TamableAnimal t && t.isTame()) return false;
        return true;
    }

    private static void freeze(ServerPlayer caster, LivingEntity e, float damage) {
        e.hurt(caster.damageSources().playerAttack(caster), damage);
        e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 100, 3));
        e.setTicksFrozen(e.getTicksRequiredToFreeze() + 120);
    }

    /** Finds the free block just above the ground near refY, or null. */
    @Nullable
    private static BlockPos findSurface(ServerLevel level, int x, int z, int refY) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int y = refY + 5; y >= refY - 8; y--) {
            p.set(x, y, z);
            BlockState here = level.getBlockState(p);
            if (!(here.isAir() || here.canBeReplaced())) continue;
            BlockPos below = new BlockPos(x, y - 1, z);
            if (level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) {
                return new BlockPos(x, y, z);
            }
        }
        return null;
    }

    private static Vec3 findImpact(ServerPlayer p, ServerLevel level, double range) {
        Vec3 eye = p.getEyePosition();
        Vec3 look = p.getLookAngle();
        Vec3 last = eye;
        for (double d = 1.0D; d <= range; d += 0.5D) {
            Vec3 pos = eye.add(look.scale(d));
            AABB box = new AABB(pos, pos).inflate(0.8D);
            List<LivingEntity> list = level.getEntitiesOfClass(LivingEntity.class, box,
                    e -> e != p && e.isAlive());
            if (!list.isEmpty()) return list.get(0).position();
            BlockPos bp = BlockPos.containing(pos);
            if (!level.getBlockState(bp).getCollisionShape(level, bp).isEmpty()) return last;
            last = pos;
        }
        return last;
    }

    private static void placeColumn(ServerLevel level, Column c, int life, RandomSource rng) {
        TempBlocks.place(level, c.pos().below(), iceBlock(rng), life + rng.nextInt(80));
        for (int i = 0; i < c.height(); i++) {
            TempBlocks.place(level, c.pos().above(i), iceBlock(rng), life + rng.nextInt(80));
        }
        if (rng.nextInt(4) == 0) {
            level.sendParticles(ParticleTypes.SNOWFLAKE,
                    c.pos().getX() + 0.5D, c.pos().getY() + 1.0D, c.pos().getZ() + 0.5D,
                    2, 0.3D, 0.3D, 0.3D, 0.02D);
        }
    }

    // ---------- the big shared effect: ice spikes erupting outwards ----------

    private static void burst(ServerPlayer caster, ServerLevel level, BlockPos center, int radius,
                              int maxHeight, int grow, float damage, int ringRadius,
                              float pillarChance, int life) {
        RandomSource rng = level.random;
        int cx = center.getX();
        int cy = center.getY();
        int cz = center.getZ();

        // damage + freeze everything in range
        AABB area = new AABB(center).inflate(radius, 4.0D, radius);
        List<LivingEntity> victims = level.getEntitiesOfClass(LivingEntity.class, area,
                e -> canHurt(caster, e));
        for (LivingEntity e : victims) {
            freeze(caster, e, damage);
            e.push(0.0D, 0.5D, 0.0D);
            e.hurtMarked = true;
        }

        level.sendParticles(ParticleTypes.SNOWFLAKE, cx + 0.5D, cy + 1.0D, cz + 0.5D,
                80, radius * 0.5D, 0.5D, radius * 0.5D, 0.05D);

        List<Column> cols = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                double dist = Math.sqrt(dx * dx + dz * dz);
                if (dist > radius) continue;
                double ex = cx + dx + 0.5D - caster.getX();
                double ez = cz + dz + 0.5D - caster.getZ();
                if (ex * ex + ez * ez < 3.5D) continue; // keep the caster's own spot clear
                BlockPos surf = findSurface(level, cx + dx, cz + dz, cy);
                if (surf == null) continue;
                float f = 1.0F - (float) (dist / radius);
                int h = 0;
                if (pillarChance > 0.0F && rng.nextFloat() < pillarChance) {
                    h = 8 + rng.nextInt(8);
                } else if (rng.nextFloat() < 0.30F + 0.45F * f) {
                    h = 1 + rng.nextInt(1 + Math.max(0, (int) (maxHeight * f)));
                }
                cols.add(new Column(surf, h, (int) (dist / Math.max(1, radius) * grow)));
            }
        }

        if (ringRadius > 0) {
            Set<Long> seen = new HashSet<>();
            int steps = ringRadius * 8;
            for (int i = 0; i < steps; i++) {
                double a = (Math.PI * 2.0D) * i / steps;
                int x = cx + (int) Math.round(Math.cos(a) * ringRadius);
                int z = cz + (int) Math.round(Math.sin(a) * ringRadius);
                if (!seen.add(BlockPos.asLong(x, 0, z))) continue;
                BlockPos surf = findSurface(level, x, z, cy);
                if (surf == null) continue;
                int h = 3 + rng.nextInt(3);
                if (rng.nextInt(9) == 0) h = 8 + rng.nextInt(9);
                cols.add(new Column(surf, h, grow + 2 + rng.nextInt(10)));
            }
        }

        cols.sort(Comparator.comparingInt(Column::delay));

        TempBlocks.schedule(new TempBlocks.Task() {
            int tick = 0;
            int idx = 0;

            @Override
            public boolean tick() {
                while (idx < cols.size() && cols.get(idx).delay() <= tick) {
                    placeColumn(level, cols.get(idx), life, rng);
                    idx++;
                }
                tick++;
                return idx >= cols.size();
            }
        });
    }

    // ---------- abilities ----------

    /** Tap right-click: ice erupts where you look / under the mob you aim at. */
    public static void powerStrike(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        Vec3 impact = findImpact(p, level, 18.0D);
        level.playSound(null, p.blockPosition(), SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 1.0F, 0.7F);
        burst(p, level, BlockPos.containing(impact), 4, 6, 5, 14.0F, 0, 0.0F, 300);
    }

    /** Hold right-click then release (2 charges): spike field all around you. */
    public static void chargedStrike(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        level.playSound(null, p.blockPosition(), SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 1.5F, 0.5F);
        level.playSound(null, p.blockPosition(), SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 1.5F, 0.6F);
        burst(p, level, p.blockPosition(), 10, 7, 10, 20.0F, 0, 0.0F, 400);
    }

    /** Shift + right-click with 3 charges: huge ice field with a wall and pillars. */
    public static void ultimate(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        level.playSound(null, p.blockPosition(), SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.PLAYERS, 2.0F, 0.6F);
        level.playSound(null, p.blockPosition(), SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 2.0F, 0.4F);
        burst(p, level, p.blockPosition(), 20, 9, 20, 40.0F, 20, 0.012F, 600);
    }

    /** Q: a wave of ice shoots forward along the ground. */
    public static void swordWave(ServerPlayer caster) {
        ServerLevel level = caster.serverLevel();
        RandomSource rng = level.random;

        Vec3 look = caster.getLookAngle();
        Vec3 flat = new Vec3(look.x, 0.0D, look.z);
        if (flat.lengthSqr() < 1.0E-4D) {
            float yaw = caster.getYRot() * Mth.DEG_TO_RAD;
            flat = new Vec3(-Mth.sin(yaw), 0.0D, Mth.cos(yaw));
        }
        final Vec3 dir = flat.normalize();
        final Vec3 perp = new Vec3(-dir.z, 0.0D, dir.x);
        final Vec3 start = caster.position().add(dir.scale(1.5D));
        final Set<UUID> hit = new HashSet<>();

        level.playSound(null, caster.blockPosition(), SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 1.5F, 1.2F);

        TempBlocks.schedule(new TempBlocks.Task() {
            double d = 0.0D;
            int refY = caster.blockPosition().getY();

            @Override
            public boolean tick() {
                for (int s = 0; s < 2; s++) {
                    d += 1.0D;
                    Vec3 c = start.add(dir.scale(d));
                    int w = 1 + (int) (d / 10.0D);
                    for (int k = -w; k <= w; k++) {
                        Vec3 pt = c.add(perp.scale(k));
                        BlockPos surf = findSurface(level, Mth.floor(pt.x), Mth.floor(pt.z), refY);
                        if (surf == null) continue;
                        if (k == 0) refY = surf.getY();
                        int h = 0;
                        if (rng.nextInt(3) == 0) h = 1 + rng.nextInt(k == 0 ? 3 : 2);
                        placeColumn(level, new Column(surf, h, 0), 200, rng);
                    }
                    AABB box = new AABB(c.x - 2.0D, refY - 2.0D, c.z - 2.0D, c.x + 2.0D, refY + 4.0D, c.z + 2.0D);
                    for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box, x -> canHurt(caster, x))) {
                        if (hit.add(e.getUUID())) {
                            freeze(caster, e, 10.0F);
                        }
                    }
                    level.sendParticles(ParticleTypes.SNOWFLAKE, c.x, refY + 1.0D, c.z, 6, 0.5D, 0.4D, 0.5D, 0.02D);
                }
                return d >= 32.0D;
            }
        });
    }
}
