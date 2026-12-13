package com.icemod;

import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;

public class IceSwordItem extends SwordItem {
    public static final int MAX_CHARGES = 3;
    public static final int PROGRESS_PER_CHARGE = 100;
    public static final int HOLD_TICKS = 20;

    private static final String CHARGES_TAG = "IceCharges";
    private static final String PROGRESS_TAG = "IceProgress";

    public IceSwordItem(Tier tier, int attackDamage, float attackSpeed, Properties properties) {
        super(tier, attackDamage, attackSpeed, properties);
    }

    // ---------- charge storage ----------

    public static int getCharges(ItemStack stack) {
        CompoundTag t = stack.getTag();
        return t == null ? 0 : t.getInt(CHARGES_TAG);
    }

    public static int getProgress(ItemStack stack) {
        CompoundTag t = stack.getTag();
        return t == null ? 0 : t.getInt(PROGRESS_TAG);
    }

    public static void setCharges(ItemStack stack, int v) {
        stack.getOrCreateTag().putInt(CHARGES_TAG, Math.max(0, Math.min(MAX_CHARGES, v)));
    }

    public static void setProgress(ItemStack stack, int v) {
        stack.getOrCreateTag().putInt(PROGRESS_TAG, Math.max(0, v));
    }

    public static void spend(ItemStack stack, int n) {
        setCharges(stack, getCharges(stack) - n);
    }

    public static boolean hasFrostWalker(LivingEntity e) {
        return EnchantmentHelper.getItemEnchantmentLevel(Enchantments.FROST_WALKER,
                e.getItemBySlot(EquipmentSlot.FEET)) > 0;
    }

    public static void showStatus(ServerPlayer player, ItemStack stack) {
        int c = getCharges(stack);
        String text = "Frost Charge: " + c + "/" + MAX_CHARGES
                + (c >= MAX_CHARGES ? " (FULL)" : " (" + getProgress(stack) + "%)");
        player.displayClientMessage(Component.literal(text), true);
    }

    public static void addProgress(ItemStack stack, int amount, ServerPlayer player, boolean notify) {
        int charges = getCharges(stack);
        if (charges >= MAX_CHARGES) return;
        if (hasFrostWalker(player)) amount *= 2; // Frost Walker boots charge faster

        int progress = getProgress(stack) + amount;
        boolean gained = false;
        while (progress >= PROGRESS_PER_CHARGE && charges < MAX_CHARGES) {
            progress -= PROGRESS_PER_CHARGE;
            charges++;
            gained = true;
        }
        if (charges >= MAX_CHARGES) progress = 0;
        setCharges(stack, charges);
        setProgress(stack, progress);

        if (gained) {
            player.level().playSound(null, player.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME,
                    SoundSource.PLAYERS, 1.0F, 0.8F + 0.3F * charges);
            showStatus(player, stack);
        } else if (notify) {
            showStatus(player, stack);
        }
    }

    // ---------- charging ----------

    @Override
    public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        boolean result = super.hurtEnemy(stack, target, attacker);
        target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 1));
        target.setTicksFrozen(target.getTicksRequiredToFreeze() + 40);
        if (attacker instanceof ServerPlayer player) {
            addProgress(stack, 20, player, true);
        }
        return result;
    }

    // Carrying the sword slowly builds energy too.
    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        super.inventoryTick(stack, level, entity, slot, selected);
        if (!level.isClientSide && entity instanceof ServerPlayer player && player.tickCount % 10 == 0) {
            addProgress(stack, 1, player, false);
        }
    }

    // Don't replay the "pull out the item" animation every time the charge changes.
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged || oldStack.getItem() != newStack.getItem();
    }

    // ---------- using the sword ----------

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.BLOCK;
    }

    @Override
    public int getUseDuration(ItemStack stack) {
        return 72000;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        int charges = getCharges(stack);

        if (charges <= 0) {
            if (!level.isClientSide && player instanceof ServerPlayer sp) {
                showStatus(sp, stack);
            }
            return InteractionResultHolder.fail(stack);
        }

        // Shift + right-click with all 3 charges = ultimate
        if (player.isShiftKeyDown() && charges >= MAX_CHARGES) {
            if (!level.isClientSide && player instanceof ServerPlayer sp) {
                setCharges(stack, 0);
                setProgress(stack, 0);
                IceAbilities.ultimate(sp);
                sp.getCooldowns().addCooldown(this, 120);
                stack.hurtAndBreak(3, sp, p -> p.broadcastBreakEvent(hand));
                showStatus(sp, stack);
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
        }

        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public void onUseTick(Level level, LivingEntity living, ItemStack stack, int remaining) {
        if (level.isClientSide || !(living instanceof ServerPlayer player)) return;
        int held = getUseDuration(stack) - remaining;
        if (held == HOLD_TICKS) {
            level.playSound(null, player.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME,
                    SoundSource.PLAYERS, 1.0F, 1.8F);
            player.displayClientMessage(Component.literal(getCharges(stack) >= 2
                    ? "Charged strike ready - release!" : "Charged strike needs 2 charges"), true);
        }
        if (held % 4 == 0) {
            ((ServerLevel) level).sendParticles(ParticleTypes.SNOWFLAKE,
                    player.getX(), player.getY() + 1.0D, player.getZ(), 3, 0.6D, 0.6D, 0.6D, 0.01D);
        }
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeLeft) {
        if (level.isClientSide || !(entity instanceof ServerPlayer player)) return;
        int held = getUseDuration(stack) - timeLeft;
        int charges = getCharges(stack);
        if (charges <= 0) return;

        if (held >= HOLD_TICKS && charges >= 2) {
            spend(stack, 2);
            IceAbilities.chargedStrike(player);
            player.getCooldowns().addCooldown(this, 30);
        } else {
            spend(stack, 1);
            IceAbilities.powerStrike(player);
            player.getCooldowns().addCooldown(this, 10);
        }
        showStatus(player, stack);
        stack.hurtAndBreak(1, player, p -> p.broadcastBreakEvent(EquipmentSlot.MAINHAND));
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        int c = getCharges(stack);
        tooltip.add(Component.literal("Frost Charge: " + c + "/" + MAX_CHARGES
                + (c >= MAX_CHARGES ? " (FULL)" : " (" + getProgress(stack) + "%)")));
        tooltip.add(Component.literal("Hit mobs or carry it to charge (Frost Walker boots = faster)"));
        tooltip.add(Component.literal("Right-click: Power Strike (1)"));
        tooltip.add(Component.literal("Hold right-click, release: Charged Strike (2)"));
        tooltip.add(Component.literal("Q: Sword Wave (1)"));
        tooltip.add(Component.literal("Shift + right-click at 3: Ultimate"));
        super.appendHoverText(stack, level, tooltip, flag);
    }
}
