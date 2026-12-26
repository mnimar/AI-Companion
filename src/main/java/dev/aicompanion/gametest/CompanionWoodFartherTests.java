package dev.aicompanion.gametest;

import dev.aicompanion.AICompanionMod;
import dev.aicompanion.entity.CompanionAgenda;
import dev.aicompanion.entity.CompanionEntity;
import dev.aicompanion.entity.CompanionEvents;
import dev.aicompanion.entity.CompanionFarRange;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * No tree within the 64 blocks a goal looks in (runs of 26.12: the goal stood): a goal's search for wood goes on farther and comes back.
 * The goal here lacks a diamond sword and has not a splinter of wood for its stick and bench.
 */
@GameTestHolder(AICompanionMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CompanionWoodFartherTests {
    private static final int START = 10;

    @AfterBatch(batch = "wood_farther") public static void after(ServerLevel level) { CompanionFixtureCleanup.afterAtomicTests(level); }

    /** A tree 76 blocks off, past the 64 he looks in: he walks there, fells it, comes back and makes the sword. */
    @GameTest(template = "large_search", batch = "wood_farther", skyAccess = true, timeoutTicks = 4800)
    public static void aTreeFartherOffIsFelledForTheGoal(GameTestHelper h) {
        CompanionEntity c = meadow(h);
        tree(h, 80, 40);
        BlockPos start = c.blockPosition();
        ServerPlayer p = goal(h, c);
        h.succeedWhen(() -> {
            h.assertTrue(state(h, p) == CompanionAgenda.State.COMPLETED, "No sword: " + report(h, p, c));
            h.assertTrue(walked(c, start) < 45, "Not back: " + report(h, p, c));
        });
    }

    @AfterBatch(batch = "wood_none") public static void noneOver(ServerLevel level) { CompanionFixtureCleanup.afterAtomicTests(level); }

    /** No tree anywhere: he looks farther, comes back and says how far he went; «продолжай» does not walk the same way again at once. */
    @GameTest(template = "large_search", batch = "wood_none", skyAccess = true, timeoutTicks = 6000)
    public static void noTreeAnywhereStopsTheGoalWithTheDistance(GameTestHelper h) {
        CompanionEntity c = meadow(h);
        BlockPos start = c.blockPosition();
        ServerPlayer p = goal(h, c);
        double[] farthest = {0};
        long[] resumed = {0};
        h.onEachTick(() -> farthest[0] = Math.max(farthest[0], walked(c, start)));
        h.succeedWhen(() -> {
            var goal = CompanionAgenda.goal(h.getLevel().getServer(), p.getUUID());
            h.assertTrue(goal.state() == CompanionAgenda.State.BLOCKED, "Not stopped: " + report(h, p, c));
            h.assertTrue(goal.reason().contains("отходил на"), "No distance: " + report(h, p, c));
            h.assertTrue(walked(c, start) < 45, "Not back: " + report(h, p, c));
            if (resumed[0] == 0) {
                h.assertTrue(farthest[0] > 60, "He did not look farther: " + farthest[0]);
                resumed[0] = h.getTick();
                farthest[0] = 0;
                h.assertTrue(CompanionAgenda.resume(p, c).success(), "Not resumed");
            }
            h.assertTrue(h.getTick() > resumed[0] + 20, "Just resumed");
            h.assertTrue(farthest[0] < 45, "Walked the same way again: " + farthest[0]);
        });
    }

    /** «За едой и деревом уходит дальше» off: the goal stops where it stands, as before. */
    @GameTest(template = "large_search", batch = "wood_none", skyAccess = true, timeoutTicks = 2400)
    public static void switchedOffHeDoesNotLookFarther(GameTestHelper h) {
        CompanionEntity c = meadow(h);
        ServerPlayer p = goal(h, c);
        CompanionFarRange.setOn(c, false);
        double[] farthest = farthest(h, c);
        h.succeedWhen(() -> {
            var goal = CompanionAgenda.goal(h.getLevel().getServer(), p.getUUID());
            h.assertTrue(goal.state() == CompanionAgenda.State.BLOCKED && farthest[0] < 45 && !goal.reason().contains("отходил"), "Went " + farthest[0] + " " + report(h, p, c));
        });
    }

    /** A direct order to fell a tree is no goal: he looks as far as ever and says there is none. */
    @GameTest(template = "large_search", batch = "wood_none", skyAccess = true, timeoutTicks = 1200)
    public static void aDirectOrderDoesNotGoFarther(GameTestHelper h) {
        CompanionEntity c = meadow(h);
        ServerPlayer p = owner(h, c);
        h.assertTrue(CompanionEvents.executeAction(p, "gather_wood", "", 3).success(), "Order not accepted");
        double[] farthest = farthest(h, c);
        h.runAtTickTime(600, () -> {
            h.assertTrue(!c.hasActiveWorkOrder() && farthest[0] < 45, "Went " + farthest[0] + " | " + c.getLastTaskResult());
            h.succeed();
        });
    }

    /** «Стоп» on the way out ends the walk. */
    @GameTest(template = "large_search", batch = "wood_none", skyAccess = true, timeoutTicks = 3000)
    public static void stopOnTheWayEndsTheWalk(GameTestHelper h) {
        CompanionEntity c = meadow(h);
        BlockPos start = c.blockPosition();
        ServerPlayer p = goal(h, c);
        long[] stopped = {0};
        double[] at = {0};
        h.onEachTick(() -> {
            if (stopped[0] == 0) {
                if (walked(c, start) < 30) return;
                stopped[0] = h.getTick();
                at[0] = walked(c, start);
                h.assertTrue(CompanionEvents.executeAction(p, "stop", "", 1).success(), "Not stopped");
                return;
            }
            h.assertTrue(walked(c, start) < at[0] + 8, "He walked on: " + report(h, p, c));
            if (h.getTick() < stopped[0] + 300) return;
            h.assertTrue(state(h, p) != CompanionAgenda.State.ACTIVE, "The goal goes on: " + report(h, p, c));
            h.succeed();
        });
    }

    @AfterBatch(batch = "wood_night") public static void nightOver(ServerLevel level) { level.setDayTime(1000); CompanionFixtureCleanup.afterAtomicTests(level); }

    /** At night the goal waits instead of stopping, and in the morning he looks farther. */
    @GameTest(template = "large_search", batch = "wood_night", skyAccess = true, timeoutTicks = 4800)
    public static void atNightTheGoalWaitsForTheMorning(GameTestHelper h) {
        CompanionEntity c = meadow(h);
        BlockPos start = c.blockPosition();
        // Set by the scene itself, not before the batch: copies of it run without the batch hooks.
        h.getLevel().setDayTime(18000);
        ServerPlayer p = goal(h, c);
        double[] farthest = farthest(h, c);
        boolean[] day = {false};
        h.runAtTickTime(1800, () -> {
            var goal = CompanionAgenda.goal(h.getLevel().getServer(), p.getUUID());
            h.assertTrue(goal.state() == CompanionAgenda.State.ACTIVE && goal.reason().contains("подожду утра"), "Not waiting: " + report(h, p, c));
            h.assertTrue(farthest[0] < 45, "Went out at night: " + farthest[0]);
            h.getLevel().setDayTime(1000);
            day[0] = true;
        });
        h.succeedWhen(() -> h.assertTrue(day[0] && walked(c, start) > 45, "Not gone by day: " + report(h, p, c)));
    }

    private static double[] farthest(GameTestHelper h, CompanionEntity c) {
        BlockPos start = c.blockPosition();
        double[] farthest = {0};
        h.onEachTick(() -> farthest[0] = Math.max(farthest[0], walked(c, start)));
        return farthest;
    }

    private static ServerPlayer owner(GameTestHelper h, CompanionEntity c) {
        ServerPlayer p = CompanionReadyFoodTests.owner(h, c);
        // «Работа вдали» on, as in the game: without it he does not leave.
        c.setLifestyle(true, false);
        return p;
    }

    private static ServerPlayer goal(GameTestHelper h, CompanionEntity c) {
        ServerPlayer p = owner(h, c);
        h.assertTrue(CompanionEvents.executeAction(p, "pursue_goal", "gear_up", 2).success(), "Goal not accepted");
        return p;
    }

    private static CompanionAgenda.State state(GameTestHelper h, ServerPlayer p) { return CompanionAgenda.goal(h.getLevel().getServer(), p.getUUID()).state(); }

    private static String report(GameTestHelper h, ServerPlayer p, CompanionEntity c) {
        var goal = CompanionAgenda.goal(h.getLevel().getServer(), p.getUUID());
        return goal.state() + " " + goal.reason() + " | " + c.getLastTaskResult() + " | " + c.getStoredItemsSummary() + " " + h.relativePos(c.blockPosition());
    }

    private static double walked(CompanionEntity c, BlockPos start) { return Math.sqrt(c.blockPosition().distSqr(start)); }

    private static void tree(GameTestHelper h, int x, int z) {
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
            h.setBlock(new BlockPos(x + dx, 4, z + dz), Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true));
        for (int y = 1; y <= 4; y++) h.setBlock(new BlockPos(x, y, z), Blocks.OAK_LOG);
    }

    /**
     * A walled meadow over the arena, and him by its corner in diamond gear but for the sword. Copies of a scene stand 133 blocks apart:
     * the tree at (80, 40) is out of the 64 blocks he looks in from the next arena's start too.
     */
    private static CompanionEntity meadow(GameTestHelper h) {
        for (int x = 4; x < 124; x++) for (int z = 4; z < 124; z++) {
            h.setBlock(new BlockPos(x, 0, z), Blocks.GRASS_BLOCK);
            if (x == 4 || x == 123 || z == 4 || z == 123) for (int y = 1; y < 5; y++) h.setBlock(new BlockPos(x, y, z), Blocks.BEDROCK);
        }
        CompanionEntity c = h.spawn(AICompanionMod.COMPANION.get(), START, 1, START);
        c.setItem(0, new ItemStack(Items.DIAMOND_PICKAXE)); c.setItem(1, new ItemStack(Items.DIAMOND, 2)); c.setItem(2, new ItemStack(Items.COOKED_BEEF, 16));
        c.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.DIAMOND_HELMET)); c.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
        c.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.DIAMOND_LEGGINGS)); c.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.DIAMOND_BOOTS));
        return c;
    }
}
