package dev.anya.carryeverything.test;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** This entire source set is excluded from the deliverable mod. */
@Mod(CarryTestMod.MOD_ID)
public final class CarryTestMod {
    public static final String MOD_ID = "carryeverything_test";
    private static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);

    public static final DeferredHolder<EntityType<?>, EntityType<FixturePig>> FIXTURE_PIG =
            ENTITIES.register("fixture_pig", () -> EntityType.Builder
                    .of(FixturePig::new, MobCategory.CREATURE)
                    .sized(0.5F, 0.6F)
                    .clientTrackingRange(8)
                    .build(MOD_ID + ":fixture_pig"));

    public CarryTestMod(IEventBus modBus) {
        ENTITIES.register(modBus);
        SpawnerSafetyFixtures.register(modBus);
        modBus.addListener(CarryTestMod::attributes);
        modBus.addListener(CarryTestMod::compatibilityTests);
        if (Boolean.getBoolean("carryeverything.ci")) {
            NeoForge.EVENT_BUS.register(NetworkFixture.class);
            NeoForge.EVENT_BUS.register(HouseNetworkFixture.class);
        }
    }

    private static void attributes(EntityAttributeCreationEvent event) {
        event.put(FIXTURE_PIG.get(), Pig.createAttributes().build());
    }

    private static void compatibilityTests(RegisterGameTestsEvent event) {
        if (ModList.get().isLoaded("carryon")) event.register(CarryOnEntryGameTests.class);
    }

    /** A registered non-minecraft namespace entity; this is not a Cobblemon or Fae stand-in. */
    public static final class FixturePig extends Pig {
        public FixturePig(EntityType<? extends Pig> type, Level level) {
            super(type, level);
        }

        @Override
        public boolean isPushable() {
            return false;
        }
    }
}
