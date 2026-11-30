package dev.anya.carryeverything.test;

import dev.anya.carryeverything.carry.CarryManager;
import dev.anya.carryeverything.compat.CarryOnCompat;
import java.lang.reflect.Method;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Registered only when the actual pinned Carry On JAR is installed in the
 * dedicated compatibility profile. These exercise both mods' ordinary
 * interaction handlers using mock server actors; they are not client tests.
 */
@PrefixGameTestTemplate(false)
public final class CarryOnEntryGameTests {
    private CarryOnEntryGameTests() {}

    @GameTest(templateNamespace = CarryTestMod.MOD_ID, template = "empty", timeoutTicks = 100)
    public static void carryon_mainhand_glove_belongs_to_carry_everything(GameTestHelper helper) throws ReflectiveOperationException {
        gloveOwnership(helper, InteractionHand.MAIN_HAND);
    }

    @GameTest(templateNamespace = CarryTestMod.MOD_ID, template = "empty", timeoutTicks = 100)
    public static void carryon_offhand_glove_belongs_to_carry_everything(GameTestHelper helper) throws ReflectiveOperationException {
        gloveOwnership(helper, InteractionHand.OFF_HAND);
    }

    private static void gloveOwnership(GameTestHelper helper, InteractionHand gloveHand) throws ReflectiveOperationException {
        ServerPlayer player = actor(helper);
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.setItemInHand(gloveHand, NetworkFixture.glove());
        Object data = data(player);
        setKey(data, true);
        Pig pig = pig(helper, 3, 1, 2);
        player.interactOn(pig, InteractionHand.MAIN_HAND);
        CarryManager manager = CarryManager.get(helper.getLevel().getServer());
        helper.assertTrue(manager.isCarried(pig), "Glove interaction did not attach through Carry Everything; " + CarryOnCompat.statusText());
        helper.assertTrue(!carrying(data), "Carry On also acquired the glove interaction");
        helper.assertTrue(!pig.isRemoved() && pig.isPassenger(), "The live entity was removed or lost its real seat");
        manager.detachAffected(pig, false);
        helper.succeed();
    }

    @GameTest(templateNamespace = CarryTestMod.MOD_ID, template = "empty", timeoutTicks = 100)
    public static void carryon_existing_cargo_is_preserved_then_places_normally(GameTestHelper helper) throws ReflectiveOperationException {
        ServerPlayer player = actor(helper);
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        Object data = data(player);
        setKey(data, true);
        Pig cargo = pig(helper, 3, 1, 2);
        UUID identity = cargo.getUUID();
        player.interactOn(cargo, InteractionHand.MAIN_HAND);
        helper.assertTrue(carrying(data), "Positive control: ordinary Carry On empty-hand pickup did not run");
        String before = content(data);
        player.tickCount += 4;
        player.setItemInHand(InteractionHand.MAIN_HAND, NetworkFixture.glove());
        Pig other = pig(helper, 3, 1, 3);
        player.interactOn(other, InteractionHand.MAIN_HAND);
        helper.assertTrue(carrying(data) && content(data).equals(before), "Conflicting glove interaction consumed or modified Carry On cargo");
        helper.assertTrue(!CarryManager.get(helper.getLevel().getServer()).isCarried(other) && !other.isRemoved(),
                "A second carry system acquired the target while Carry On already owned cargo");
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.tickCount += 4;
        BlockPos floor = helper.absolutePos(new BlockPos(3, 0, 4));
        player.gameMode.useItemOn(player, player.level(), ItemStack.EMPTY, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(floor).add(0, 0.5, 0), Direction.UP, floor, false));
        helper.assertTrue(!carrying(data), "Removing the glove did not allow normal Carry On placement");
        var restored = helper.getLevel().getEntity(identity);
        helper.assertTrue(restored != null && restored.isAlive(), "Carry On did not restore the same live entity identity");
        helper.succeed();
    }

    @GameTest(templateNamespace = CarryTestMod.MOD_ID, template = "empty", timeoutTicks = 100)
    public static void carryon_cannot_consume_cargo_by_stacking_onto_our_tree(GameTestHelper helper) throws ReflectiveOperationException {
        ServerPlayer carrier = actor(helper);
        ServerPlayer other = actor(helper);
        Vec3 otherPosition = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 1, 4)));
        other.setPos(otherPosition.x, otherPosition.y, otherPosition.z);
        other.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        Pig ours = pig(helper, 3, 1, 2);
        carrier.interactOn(ours, InteractionHand.MAIN_HAND);
        CarryManager manager = CarryManager.get(helper.getLevel().getServer());
        helper.assertTrue(manager.isCarried(ours), "Carry Everything positive control did not establish a tree");
        Object data = data(other);
        setKey(data, true);
        Pig cargo = pig(helper, 2, 1, 4);
        other.interactOn(cargo, InteractionHand.MAIN_HAND);
        helper.assertTrue(carrying(data), "Carry On positive control did not establish held cargo");
        String before = content(data);
        other.tickCount += 4;
        Vec3 nearby = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2, 1, 2)));
        other.setPos(nearby.x, nearby.y, nearby.z);
        other.interactOn(ours, InteractionHand.MAIN_HAND);
        helper.assertTrue(carrying(data) && content(data).equals(before), "Carry On stacking consumed held cargo on our seat tree");
        helper.assertTrue(manager.isCarried(ours) && ours.isPassenger() && !ours.isRemoved(), "Carry On stacking damaged our live seat tree");
        manager.detachAffected(ours, false);
        data.getClass().getMethod("clear").invoke(data);
        helper.succeed();
    }

    @GameTest(templateNamespace = CarryTestMod.MOD_ID, template = "empty", timeoutTicks = 100)
    public static void carryon_pickup_key_cannot_start_second_carry_on_our_carrier(GameTestHelper helper) throws ReflectiveOperationException {
        ServerPlayer player = actor(helper);
        Pig ours = pig(helper, 3, 1, 2);
        player.interactOn(ours, InteractionHand.MAIN_HAND);
        CarryManager manager = CarryManager.get(helper.getLevel().getServer());
        helper.assertTrue(manager.isCarried(ours), "Carry Everything positive control did not attach");
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.tickCount += 4;
        Object data = data(player);
        setKey(data, true);
        Pig other = pig(helper, 3, 1, 3);
        player.interactOn(other, InteractionHand.MAIN_HAND);
        helper.assertTrue(!carrying(data), "Carry On started a competing carry on our tree member");
        helper.assertTrue(!other.isRemoved() && manager.isCarried(ours), "Blocked Carry On pickup mutated either live entity");
        manager.detachAffected(ours, false);
        helper.succeed();
    }

    private static ServerPlayer actor(GameTestHelper helper) {
        ServerPlayer player = CarryEntryGameTests.actor(helper);
        // FakePlayer.tick() is intentionally empty; model an already-active actor
        // so upstream's 'not in the pickup tick' guard is exercised accurately.
        player.tickCount = 20;
        return player;
    }

    private static Pig pig(GameTestHelper helper, int x, int y, int z) {
        Pig pig = helper.spawn(EntityType.PIG, new BlockPos(x, y, z));
        pig.setNoAi(true);
        return pig;
    }

    private static Object data(ServerPlayer player) throws ReflectiveOperationException {
        Class<?> manager = Class.forName("tschipp.carryon.common.carry.CarryOnDataManager");
        Method getter = manager.getMethod("getCarryData", Player.class);
        return getter.invoke(null, player);
    }

    private static void setKey(Object data, boolean pressed) throws ReflectiveOperationException {
        data.getClass().getMethod("setKeyPressed", boolean.class).invoke(data, pressed);
    }

    private static boolean carrying(Object data) throws ReflectiveOperationException {
        return (boolean) data.getClass().getMethod("isCarrying").invoke(data);
    }

    private static String content(Object data) throws ReflectiveOperationException {
        return ((CompoundTag) data.getClass().getMethod("getContentNbt").invoke(data)).toString();
    }
}
