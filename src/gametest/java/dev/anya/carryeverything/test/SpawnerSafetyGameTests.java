package dev.anya.carryeverything.test;

import com.mojang.authlib.GameProfile;
import dev.anya.carryeverything.CarryInteractions;
import dev.anya.carryeverything.block.BlockCarryService;
import dev.anya.carryeverything.house.PlacementLedger;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Negative server gameplay-entry checks using mock actors and seeded fixture provenance.
 * They do not establish connected-client or external dungeon-mod compatibility. The
 * network probe separately covers a Creative vanilla spawner and its full payload.
 */
@GameTestHolder(CarryTestMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SpawnerSafetyGameTests {
    private SpawnerSafetyGameTests() {}

    @GameTest(template = "empty", timeoutTicks = 80)
    public static void creative_spawner_config_deny_beats_explicit_allow(GameTestHelper helper) {
        assertRejected(helper, Blocks.SPAWNER, true, "excluded by the server");
    }

    @GameTest(template = "empty", timeoutTicks = 80)
    public static void creative_trial_spawner_stays_protected_despite_allow(GameTestHelper helper) {
        assertRejected(helper, Blocks.TRIAL_SPAWNER, false, "protected, immune, or unbreakable");
    }

    @GameTest(template = "empty", timeoutTicks = 80)
    public static void creative_unknown_spawner_fixture_rejects_explicit_allow(GameTestHelper helper) {
        assertRejected(helper, SpawnerSafetyFixtures.UNKNOWN_SPAWNER.get(), false, "unverified mechanics");
    }

    private static void assertRejected(GameTestHelper helper, Block block,
                                       boolean configuredDeny, String expectedFeedback) {
        BlockCarryService.Rules previous = BlockCarryService.rules();
        SpawnerActor actor = actor(helper);
        BlockPos source = helper.absolutePos(new BlockPos(3, 1, 2));
        ServerLevel level = helper.getLevel();
        try {
            String id = BuiltInRegistries.BLOCK.getKey(block).toString();
            BlockCarryService.configure(new BlockCarryService.Rules(true,
                    previous.allowModdedPlainBlocks(), previous.toughHardness(),
                    previous.minimumPickupTicks(), previous.maximumPickupTicks(),
                    including(previous.allowedBlocks(), id),
                    configuredDeny ? including(previous.deniedBlocks(), id) : previous.deniedBlocks(),
                    previous.claimModIds()));
            level.setBlock(source, block.defaultBlockState(), Block.UPDATE_ALL);
            helper.assertTrue(level.getBlockState(source).is(block), "Spawner fixture was not installed");
            helper.assertTrue(level.getBlockEntity(source) != null, "Spawner fixture lacks its registered block entity");
            // Seed known provenance to ensure the ordinary spawner reaches the
            // intended deny rule instead of merely failing unknown placement.
            PlacementLedger.record(level, source, actor.getUUID());
            helper.assertTrue(actor.getUUID().equals(PlacementLedger.owner(level, source)),
                    "Spawner fixture provenance was not established");
            CompoundTag before = level.getBlockEntity(source).saveWithFullMetadata(level.registryAccess());

            clickWithGlove(actor, source);

            helper.assertTrue(actor.feedback.contains(expectedFeedback),
                    "Glove interaction did not reach the intended safety rule: " + actor.feedback);
            helper.assertTrue(level.getBlockState(source).is(block), "A rejected spawner was removed");
            helper.assertTrue(level.getBlockEntity(source) != null, "A rejected spawner lost its block entity");
            helper.assertTrue(before.equals(level.getBlockEntity(source).saveWithFullMetadata(level.registryAccess())),
                    "A rejected spawner's complete saved payload changed");
            helper.assertTrue(!BlockCarryService.hasBlock(actor), "A rejected spawner entered custody");
            helper.assertTrue(actor.getUUID().equals(PlacementLedger.owner(level, source)),
                    "A rejected pickup invalidated the source provenance");
            helper.succeed();
        } finally {
            BlockCarryService.cancelPickup(actor);
            CarryInteractions.forget(actor);
            PlacementLedger.forget(level, source);
            BlockCarryService.configure(previous);
        }
    }

    private static List<String> including(List<String> selectors, String id) {
        List<String> result = new ArrayList<>(selectors);
        if (!result.contains(id)) result.add(id);
        return List.copyOf(result);
    }

    private static SpawnerActor actor(GameTestHelper helper) {
        for (int x = 0; x < 8; x++) for (int z = 0; z < 8; z++) {
            helper.setBlock(new BlockPos(x, 0, z), Blocks.SMOOTH_STONE);
            for (int y = 1; y < 8; y++) helper.setBlock(new BlockPos(x, y, z), Blocks.AIR);
        }
        SpawnerActor actor = new SpawnerActor(helper.getLevel(),
                new GameProfile(UUID.randomUUID(), "CarrySpawnerTest"));
        actor.setGameMode(GameType.CREATIVE);
        Vec3 position = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 1, 2)));
        actor.setPos(position.x, position.y, position.z);
        actor.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_PICKAXE));
        actor.setItemInHand(InteractionHand.OFF_HAND, NetworkFixture.glove());
        return actor;
    }

    private static void clickWithGlove(SpawnerActor actor, BlockPos source) {
        Vec3 hit = Vec3.atCenterOf(source).add(-0.5, 0, 0);
        Vec3 delta = hit.subtract(actor.getEyePosition());
        actor.setYRot((float) (Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90));
        actor.setXRot((float) -Math.toDegrees(Math.atan2(delta.y, Math.hypot(delta.x, delta.z))));
        actor.gameMode.useItemOn(actor, actor.level(), actor.getMainHandItem(), InteractionHand.MAIN_HAND,
                new BlockHitResult(hit, Direction.WEST, source, false));
    }

    private static final class SpawnerActor extends FakePlayer {
        private String feedback = "no feedback emitted";
        private SpawnerActor(ServerLevel level, GameProfile profile) { super(level, profile); }
        @Override
        public void displayClientMessage(Component message, boolean actionBar) { feedback = message.getString(); }
    }
}
