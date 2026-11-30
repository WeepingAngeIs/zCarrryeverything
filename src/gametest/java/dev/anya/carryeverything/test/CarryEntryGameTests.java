package dev.anya.carryeverything.test;

import com.mojang.authlib.GameProfile;
import dev.anya.carryeverything.block.BlockCarryService;
import dev.anya.carryeverything.carry.CarryManager;
import dev.anya.carryeverything.carry.SafeGround;
import dev.anya.carryeverything.carry.SeatSlot;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Server-side gameplay-entry regression checks. These intentionally use mock
 * actors and are not evidence of login, client rendering, or multiplayer input.
 * The separate network probe covers actual connected ServerPlayers.
 */
@GameTestHolder(CarryTestMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CarryEntryGameTests {
    private CarryEntryGameTests() {}

    @GameTest(template = "empty", timeoutTicks = 80)
    public static void vanilla_entity_is_carried_through_player_interaction(GameTestHelper helper) {
        ServerPlayer player = actor(helper);
        Pig pig = helper.spawn(EntityType.PIG, new BlockPos(3, 1, 2));
        pig.setNoAi(true);
        assertPrepared(helper, player, pig);
        player.interactOn(pig, InteractionHand.MAIN_HAND);
        CarryManager manager = CarryManager.get(helper.getLevel().getServer());
        helper.assertTrue(manager.isCarried(pig), diagnostics(player, pig, manager));
        helper.assertTrue(player.getUUID().equals(manager.carrierOf(pig)), "Pig has the wrong carrier");
        helper.assertTrue(pig.isPassenger(), "Carried pig lacks its actual seat passenger relationship");
        manager.detachAffected(pig, false);
        helper.assertTrue(!pig.isPassenger(), "Detach retained a stale passenger relationship");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 80)
    public static void own_tree_push_is_suppressed_without_suppressing_other_impulses(GameTestHelper helper) {
        ServerPlayer actor = actor(helper);
        CarryManager manager = CarryManager.get(helper.getLevel().getServer());
        CarryManager.Rules previous = manager.rules();
        Pig carrier = helper.spawn(EntityType.PIG, new BlockPos(3, 1, 2));
        Pig rider = helper.spawn(EntityType.PIG, new BlockPos(3, 1, 3));
        Pig outsider = helper.spawn(EntityType.PIG, new BlockPos(4, 1, 2));
        carrier.setNoAi(true); rider.setNoAi(true); outsider.setNoAi(true);
        try {
            manager.configure(new CarryManager.Rules(16, 16, true, true, true, 4, 8,
                    List.of(), List.of("minecraft:ender_dragon", "minecraft:wither"), 0.08F));
            // The production admin entry creates the real seat and passenger
            // relationships. A mock actor is only the command source.
            helper.getLevel().getServer().getCommands().performPrefixedCommand(
                    actor.createCommandSourceStack().withPermission(4),
                    "carry seatmob " + carrier.getStringUUID() + " " + rider.getStringUUID() + " head");
            helper.assertTrue(manager.isCarried(rider) && carrier.getUUID().equals(manager.carrierOf(rider))
                    && rider.isPassenger(), "Production seatmob did not establish the physics fixture: " + feedback(actor));
            // Interpolation can offset an overlapping body without changing its
            // logical seat parent. A nonzero offset makes vanilla pair pushing
            // produce an impulse unless the narrow same-tree exemption applies.
            rider.setPos(carrier.getX() + 0.125, rider.getY(), carrier.getZ());
            carrier.setDeltaMovement(Vec3.ZERO); rider.setDeltaMovement(Vec3.ZERO);
            carrier.push(rider);
            rider.push(carrier);
            helper.assertTrue(carrier.getDeltaMovement().lengthSqr() == 0
                    && rider.getDeltaMovement().lengthSqr() == 0,
                    "Native entity-to-entity pushing propelled members of their own carry tree");

            outsider.setPos(carrier.getX() + 0.25, carrier.getY(), carrier.getZ());
            outsider.setDeltaMovement(Vec3.ZERO);
            carrier.push(outsider);
            helper.assertTrue(carrier.getDeltaMovement().horizontalDistanceSqr() > 0
                    && outsider.getDeltaMovement().horizontalDistanceSqr() > 0,
                    "The same-tree exemption suppressed a real outsider collision impulse");

            carrier.setDeltaMovement(Vec3.ZERO); rider.setDeltaMovement(Vec3.ZERO);
            Vec3 impulse = new Vec3(0.25, 0.1, -0.15);
            carrier.push(impulse.x, impulse.y, impulse.z);
            rider.push(impulse.x, impulse.y, impulse.z);
            helper.assertTrue(carrier.getDeltaMovement().distanceToSqr(impulse) < 1.0E-12
                    && rider.getDeltaMovement().distanceToSqr(impulse) < 1.0E-12,
                    "Ordinary explicit knockback was suppressed for a carry-tree member");
            helper.succeed();
        } finally {
            manager.detachAffected(carrier, false);
            manager.configure(previous);
        }
    }

    @GameTest(template = "empty", timeoutTicks = 80)
    public static void registered_modded_fixture_uses_same_interaction(GameTestHelper helper) {
        ServerPlayer player = actor(helper);
        CarryTestMod.FixturePig pig = helper.spawn(CarryTestMod.FIXTURE_PIG.get(), new BlockPos(3, 1, 2));
        pig.setNoAi(true);
        assertPrepared(helper, player, pig);
        player.interactOn(pig, InteractionHand.MAIN_HAND);
        CarryManager manager = CarryManager.get(helper.getLevel().getServer());
        helper.assertTrue(manager.isCarried(pig), diagnostics(player, pig, manager));
        manager.detachAffected(pig, false);
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 80)
    public static void earlier_protection_event_cancels_entity_carry(GameTestHelper helper) {
        ServerPlayer player = actor(helper);
        Pig pig = helper.spawn(EntityType.PIG, new BlockPos(3, 1, 2));
        pig.setNoAi(true);
        assertPrepared(helper, player, pig);
        pig.addTag("carry-ci-denied");
        player.interactOn(pig, InteractionHand.MAIN_HAND);
        CarryManager manager = CarryManager.get(helper.getLevel().getServer());
        helper.assertTrue(!manager.isCarried(pig) && !pig.isPassenger(), "Canceled interaction bypassed protection");
        pig.removeTag("carry-ci-denied");
        player.interactOn(pig, InteractionHand.MAIN_HAND);
        helper.assertTrue(manager.isCarried(pig), diagnostics(player, pig, manager));
        manager.detachAffected(pig, false);
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 80)
    public static void bedrock_is_unchanged_at_block_interaction_entry(GameTestHelper helper) {
        ServerPlayer player = actor(helper);
        BlockPos pos = helper.absolutePos(new BlockPos(3, 1, 2));
        helper.getLevel().setBlock(pos, Blocks.BEDROCK.defaultBlockState(), 3);
        clickBlock(player, pos);
        helper.assertTrue(feedback(player).contains("protected") || feedback(player).contains("unbreakable"),
                "Bedrock test did not reach the block policy: " + feedback(player));
        helper.assertTrue(helper.getLevel().getBlockState(pos).is(Blocks.BEDROCK), "Bedrock was removed");
        helper.assertTrue(!BlockCarryService.hasBlock(player), "Bedrock entered custody");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 80)
    public static void wrong_tool_cannot_pick_up_obsidian(GameTestHelper helper) {
        ServerPlayer player = actor(helper);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WOODEN_PICKAXE));
        player.setItemInHand(InteractionHand.OFF_HAND, NetworkFixture.glove());
        BlockPos pos = helper.absolutePos(new BlockPos(3, 1, 2));
        helper.getLevel().setBlock(pos, Blocks.OBSIDIAN.defaultBlockState(), 3);
        clickBlock(player, pos);
        helper.assertTrue(feedback(player).contains("tool") || feedback(player).contains("harvest"),
                "Wrong-tool test did not reach the tool policy: " + feedback(player));
        helper.assertTrue(helper.getLevel().getBlockState(pos).is(Blocks.OBSIDIAN), "Wrong tool removed obsidian");
        helper.assertTrue(!BlockCarryService.hasBlock(player), "Wrong tool acquired obsidian");
        BlockCarryService.cancelPickup(player);
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 80)
    public static void survival_spawner_pickup_fails_closed(GameTestHelper helper) {
        ServerPlayer player = actor(helper);
        BlockPos pos = helper.absolutePos(new BlockPos(3, 1, 2));
        helper.getLevel().setBlock(pos, Blocks.SPAWNER.defaultBlockState(), 3);
        clickBlock(player, pos);
        helper.assertTrue(feedback(player).contains("Only Creative"),
                "Spawner test did not reach the Creative gate: " + feedback(player));
        helper.assertTrue(helper.getLevel().getBlockState(pos).is(Blocks.SPAWNER), "Survival player removed a spawner");
        helper.assertTrue(!BlockCarryService.hasBlock(player), "Survival spawner entered custody");
        helper.succeed();
    }

    static ServerPlayer actor(GameTestHelper helper) {
        // Prepare the collision scene explicitly rather than depending on how
        // the GameTest server positions template layers above its flat world.
        for (int x = 0; x < 8; x++) for (int z = 0; z < 8; z++) {
            helper.setBlock(new BlockPos(x, 0, z), Blocks.SMOOTH_STONE);
            for (int y = 1; y < 8; y++) helper.setBlock(new BlockPos(x, y, z), Blocks.AIR);
        }
        ServerPlayer player = new EntryActor(helper.getLevel(),
                new GameProfile(UUID.randomUUID(), "CarryEntryTest"));
        player.setGameMode(GameType.SURVIVAL);
        Vec3 pos = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 1, 2)));
        player.setPos(pos.x, pos.y, pos.z);
        player.setItemInHand(InteractionHand.MAIN_HAND, NetworkFixture.glove());
        player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        CarryManager manager = CarryManager.get(helper.getLevel().getServer());
        manager.configure(new CarryManager.Rules(16, 16, true, false, true, 4, 8,
                List.of(), List.of("minecraft:ender_dragon", "minecraft:wither"), 0.08F));
        return player;
    }

    private static void clickBlock(ServerPlayer player, BlockPos pos) {
        Vec3 hit = Vec3.atCenterOf(pos).add(-0.5, 0, 0);
        Vec3 delta = hit.subtract(player.getEyePosition());
        player.setYRot((float) (Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90));
        player.setXRot((float) -Math.toDegrees(Math.atan2(delta.y, Math.hypot(delta.x, delta.z))));
        player.gameMode.useItemOn(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND,
                new BlockHitResult(hit, Direction.WEST, pos, false));
    }

    private static String diagnostics(ServerPlayer player, LivingEntity target, CarryManager manager) {
        return "Interaction did not attach: feedback=" + feedback(player)
                + "; canAttach=" + manager.canAttach(player, player, target, SeatSlot.HEAD)
                + "; player=" + player.position() + "; target=" + target.position()
                + "; sourceGround=" + SafeGround.safe(player.serverLevel(), target, target.position())
                + "; seatClear=" + SafeGround.clear(player.serverLevel(), target,
                        CarryManager.seatPosition(player, target, SeatSlot.HEAD, player.position()));
    }

    private static String feedback(ServerPlayer player) {
        return player instanceof EntryActor actor ? actor.feedback : "not captured";
    }

    private static void assertPrepared(GameTestHelper helper, ServerPlayer player, LivingEntity target) {
        BlockPos floor = target.blockPosition().below();
        helper.assertTrue(SafeGround.safe(player.serverLevel(), target, target.position()),
                "Fixture source lacks support: " + player.serverLevel().getBlockState(floor)
                        + "; playerEyes=" + player.getEyePosition() + "; targetEyes=" + target.getEyePosition());
        helper.assertTrue(player.hasLineOfSight(target),
                "Fixture has obstructed sight: playerEyes=" + player.getEyePosition() + "; targetEyes=" + target.getEyePosition());
    }

    private static final class EntryActor extends FakePlayer {
        private String feedback = "no feedback emitted";
        private EntryActor(ServerLevel level, GameProfile profile) { super(level, profile); }
        @Override
        public void displayClientMessage(Component message, boolean actionBar) { feedback = message.getString(); }
    }
}
