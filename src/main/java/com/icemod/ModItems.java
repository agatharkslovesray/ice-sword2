package com.icemod;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.Tiers;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public class ModItems {
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, IceMod.MODID);

    public static final RegistryObject<Item> ICE_SWORD = ITEMS.register("ice_sword",
            () -> new IceSwordItem(Tiers.DIAMOND, 3, -2.4F, new Item.Properties()));

    public static final RegistryObject<Item> ICE_WINGS = ITEMS.register("ice_wings",
            () -> new IceWingsItem(new Item.Properties().durability(2000).rarity(Rarity.EPIC)));
}
