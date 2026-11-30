package dev.anya.carryeverything.house;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class HouseEntities {
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, "carryeverything");
    public static final DeferredHolder<EntityType<?>, EntityType<HouseBodyEntity>> BODY = TYPES.register("house_body",
            () -> EntityType.Builder.<HouseBodyEntity>of(HouseBodyEntity::new, MobCategory.MISC)
                    .sized(0.01F, 0.01F).clientTrackingRange(64).updateInterval(1).noSummon()
                    .build("carryeverything:house_body"));
    private HouseEntities() {}
    public static void register(IEventBus bus) { TYPES.register(bus); }
}
