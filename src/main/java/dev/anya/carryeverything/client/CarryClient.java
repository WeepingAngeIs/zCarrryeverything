package dev.anya.carryeverything.client;

import dev.anya.carryeverything.carry.CarryEntities;
import dev.anya.carryeverything.carry.CarrySeatEntity;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid="carryeverything",bus=EventBusSubscriber.Bus.MOD,value=Dist.CLIENT)
public final class CarryClient {
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event){event.registerEntityRenderer(CarryEntities.SEAT.get(),SeatRenderer::new);}
    private static final class SeatRenderer extends EntityRenderer<CarrySeatEntity> {
        SeatRenderer(EntityRendererProvider.Context context){super(context);}
        @Override public ResourceLocation getTextureLocation(CarrySeatEntity entity){return ResourceLocation.withDefaultNamespace("textures/misc/white.png");}
    }
}
