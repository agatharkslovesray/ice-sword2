package com.icemod;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = IceMod.MODID)
public class IceEvents {

    /** Pressing Q with the Ice Sword (and at least 1 charge) releases a sword wave instead of dropping it. */
    @SubscribeEvent
    public static void onItemToss(ItemTossEvent event) {
        Player player = event.getPlayer();
        if (!(player instanceof ServerPlayer sp)) return;

        ItemStack tossed = event.getEntity().getItem();
        if (!(tossed.getItem() instanceof IceSwordItem sword)) return;
        if (sp.isShiftKeyDown() || IceSwordItem.getCharges(tossed) <= 0) return; // Shift+Q = normal drop
        if (sp.containerMenu != sp.inventoryMenu) return;

        int slot = sp.getInventory().selected;
        if (!sp.getInventory().getItem(slot).isEmpty()) return;

        event.setCanceled(true);
        sp.getInventory().setItem(slot, tossed);
        sp.inventoryMenu.sendAllDataToRemote();

        if (sp.getCooldowns().isOnCooldown(sword)) return;
        IceSwordItem.spend(tossed, 1);
        IceAbilities.swordWave(sp);
        sp.getCooldowns().addCooldown(sword, 10);
        IceSwordItem.showStatus(sp, tossed);
    }
}
