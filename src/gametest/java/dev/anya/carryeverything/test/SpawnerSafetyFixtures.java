package dev.anya.carryeverything.test;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SpawnerBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Test-only unknown spawner implementation, not an integration with a dungeon mod. */
public final class SpawnerSafetyFixtures {
    private static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(Registries.BLOCK, CarryTestMod.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, CarryTestMod.MOD_ID);

    public static final DeferredHolder<Block, UnknownSpawnerBlock> UNKNOWN_SPAWNER =
            BLOCKS.register("unknown_spawner_fixture", () -> new UnknownSpawnerBlock(
                    BlockBehaviour.Properties.of().strength(5.0F).requiresCorrectToolForDrops().noOcclusion()));
    private static final DeferredHolder<BlockEntityType<?>, BlockEntityType<UnknownSpawnerBlockEntity>> UNKNOWN_SPAWNER_ENTITY =
            BLOCK_ENTITIES.register("unknown_spawner_fixture", () -> BlockEntityType.Builder
                    .of(UnknownSpawnerBlockEntity::new, UNKNOWN_SPAWNER.get()).build(null));

    private SpawnerSafetyFixtures() {}

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        BLOCK_ENTITIES.register(bus);
    }

    /** Subclassing SpawnerBlock must not grant exact vanilla-spawner eligibility. */
    public static final class UnknownSpawnerBlock extends SpawnerBlock {
        private UnknownSpawnerBlock(BlockBehaviour.Properties properties) { super(properties); }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new UnknownSpawnerBlockEntity(pos, state);
        }
    }

    /** A correctly registered, dormant fixture entity avoids invalid vanilla type/block combinations. */
    private static final class UnknownSpawnerBlockEntity extends BlockEntity {
        private UnknownSpawnerBlockEntity(BlockPos pos, BlockState state) {
            super(UNKNOWN_SPAWNER_ENTITY.get(), pos, state);
        }
    }
}
