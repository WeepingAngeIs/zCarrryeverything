package dev.anya.carryeverything;

import com.mojang.logging.LogUtils;
import dev.anya.carryeverything.carry.CarryEntities;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

@Mod(CarryEverything.MOD_ID)
public final class CarryEverything {
    public static final String MOD_ID = "carryeverything";
    public static final Logger LOGGER = LogUtils.getLogger();
    public CarryEverything(IEventBus bus, ModContainer container) {
        CarryItems.register(bus);
        CarryEntities.register(bus);
        dev.anya.carryeverything.block.CustodyReservations.register(bus);
        dev.anya.carryeverything.house.HouseEntities.register(bus);
        dev.anya.carryeverything.house.network.HouseNetwork.register(bus);
        bus.addListener((net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent event) ->
                event.enqueueWork(() -> {
                    dev.anya.carryeverything.block.FtbChunksAdapter.tryRegister();
                    dev.anya.carryeverything.block.OpacAdapter.tryRegister();
                }));
        container.registerConfig(ModConfig.Type.SERVER, CarryConfig.SPEC);
        NeoForge.EVENT_BUS.register(CarryEvents.class);
        NeoForge.EVENT_BUS.register(CarryInteractions.class);
        NeoForge.EVENT_BUS.register(CarryCommands.class);
        NeoForge.EVENT_BUS.register(dev.anya.carryeverything.house.PlacementLedger.class);
        dev.anya.carryeverything.compat.CarryOnCompat.register(NeoForge.EVENT_BUS);
    }
}
