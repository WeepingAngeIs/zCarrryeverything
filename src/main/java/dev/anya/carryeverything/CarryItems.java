package dev.anya.carryeverything;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class CarryItems {
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(Registries.ITEM, CarryEverything.MOD_ID);
    public static final DeferredHolder<Item, Item> GLOVE = ITEMS.register("carry_glove", () -> new Item(new Item.Properties().stacksTo(1)));
    public static void register(IEventBus bus) { ITEMS.register(bus); }
    private CarryItems() { }
}
