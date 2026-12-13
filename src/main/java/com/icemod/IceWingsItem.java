package com.icemod;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ElytraItem;
import net.minecraft.world.item.ItemStack;

/** Elytra that never wears out, so you can glide as long as you like. */
public class IceWingsItem extends ElytraItem {
    public IceWingsItem(Properties properties) {
        super(properties);
    }

    public boolean canElytraFly(ItemStack stack, LivingEntity entity) {
        return true;
    }

    public boolean elytraFlightTick(ItemStack stack, LivingEntity entity, int flightTicks) {
        return true;
    }
}
