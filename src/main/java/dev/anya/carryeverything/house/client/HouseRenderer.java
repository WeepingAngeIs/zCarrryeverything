package dev.anya.carryeverything.house.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.anya.carryeverything.block.AssemblyCustodyService.HouseBlock;
import dev.anya.carryeverything.house.HouseBodyEntity;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Vanilla state meshes and neutral closed storage models. No inventory data or live block mechanics. */
public final class HouseRenderer extends EntityRenderer<HouseBodyEntity> {
    private final Map<BlockState, BlockEntity> neutralStorage = new HashMap<>();
    public HouseRenderer(EntityRendererProvider.Context context) { super(context); shadowRadius = 0; }

    @Override public void render(HouseBodyEntity body, float yaw, float partialTick, PoseStack poses, MultiBufferSource buffers, int light) {
        Minecraft minecraft = Minecraft.getInstance();
        for (HouseBlock cell : body.cells()) {
            poses.pushPose();
            poses.translate(cell.offset().getX(), cell.offset().getY(), cell.offset().getZ());
            BlockPos position = BlockPos.containing(body.position()).offset(cell.offset());
            int cellLight = LevelRenderer.getLightColor(body.level(), position);
            if (cell.state().getRenderShape() == RenderShape.ENTITYBLOCK_ANIMATED) {
                BlockEntity neutral = neutralStorage.computeIfAbsent(cell.state(), state -> {
                    if (!(state.getBlock() instanceof EntityBlock entityBlock)) return null;
                    BlockEntity made = entityBlock.newBlockEntity(BlockPos.ZERO, state);
                    return made instanceof ChestBlockEntity || made instanceof ShulkerBoxBlockEntity ? made : null;
                });
                if (neutral != null) {
                    neutral.setLevel(body.level());
                    BlockEntityRenderer<BlockEntity> renderer = minecraft.getBlockEntityRenderDispatcher().getRenderer(neutral);
                    if (renderer != null) renderer.render(neutral, partialTick, poses, buffers, cellLight, OverlayTexture.NO_OVERLAY);
                }
            } else {
                minecraft.getBlockRenderer().renderSingleBlock(cell.state(), poses, buffers, cellLight, OverlayTexture.NO_OVERLAY);
            }
            poses.popPose();
        }
        super.render(body, yaw, partialTick, poses, buffers, light);
    }
    @Override public ResourceLocation getTextureLocation(HouseBodyEntity body) {
        return ResourceLocation.withDefaultNamespace("textures/atlas/blocks.png");
    }
}
