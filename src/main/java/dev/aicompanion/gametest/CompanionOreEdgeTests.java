package dev.aicompanion.gametest;

import dev.aicompanion.AICompanionMod;
import dev.aicompanion.entity.CompanionEntity;
import dev.aicompanion.entity.CompanionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Ore dug from the corner of a block of rock with a deep drop on two sides: he must not end up at the bottom. */
@GameTestHolder(AICompanionMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CompanionOreEdgeTests {
    private static final int TOP = 19; // feet level on the rock

    @GameTest(template = "tall_tree", timeoutTicks = 1200)
    public static void oreFromTheCornerOverADropAloneKeepsHimUp(GameTestHelper h) { run(h, false); }

    @GameTest(template = "tall_tree", timeoutTicks = 1200)
    public static void oreFromTheCornerOverADropWithThePlayerInHimKeepsHimUp(GameTestHelper h) { run(h, true); }

    private static void run(GameTestHelper h, boolean playerInHim) {
        for (int x = 0; x < 32; x++) for (int z = 0; z < 32; z++) {
            h.setBlock(new BlockPos(x, 0, z), Blocks.BEDROCK);
            for (int y = 1; y < 24; y++) h.setBlock(new BlockPos(x, y, z), x >= 4 && x <= 16 && z >= 12 && z <= 20 && y < TOP ? Blocks.STONE : Blocks.AIR);
        }
        BlockPos ore = new BlockPos(11, 15, 20); h.setBlock(ore, Blocks.IRON_ORE);
        CompanionEntity companion = h.spawn(AICompanionMod.COMPANION.get(), 16.5f, TOP, 20.5f);
        ServerPlayer owner = h.makeMockServerPlayerInLevel();
        Vec3 aside = h.absoluteVec(new Vec3(8.5, TOP, 14.5));
        owner.teleportTo(aside.x, aside.y, aside.z);
        companion.setOwnerId(owner.getUUID());
        owner.getPersistentData().putUUID("aicompanion:canonical_companion", companion.getUUID());
        CompanionEvents.getOwnedCompanion(owner);
        companion.setSearchRadius(16);
        companion.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.STONE_PICKAXE));
        double floor = h.absolutePos(new BlockPos(0, TOP, 0)).getY();
        double[] lowest = {companion.getY()};
        int[] ticks = {0};
        if (playerInHim) {
            CompanionMineWorldProbe.passThrough(owner);
            // Every mock player is "test-mock-player" and teams go by name (and into the saved world): leave the team on any end.
            h.testInfo.addListener(new GameTestListener() {
                private void leave() { var board = owner.server.getScoreboard(); var team = board.getPlayerTeam("aicompanion_probe"); if (team != null) board.removePlayerTeam(team); }
                @Override public void testStructureLoaded(GameTestInfo info) {}
                @Override public void testPassed(GameTestInfo info, GameTestRunner runner) { leave(); }
                @Override public void testFailed(GameTestInfo info, GameTestRunner runner) { leave(); }
                @Override public void testAddedForRerun(GameTestInfo old, GameTestInfo fresh, GameTestRunner runner) {}
            });
        }
        h.onEachTick(() -> {
            lowest[0] = Math.min(lowest[0], companion.getY());
            // As the mine-world probe does: every 10 ticks its stand-in player is put right where Oleg stands.
            if (playerInHim && ++ticks[0] % 10 == 0) owner.teleportTo(companion.getX(), companion.getY(), companion.getZ());
        });
        h.assertTrue(companion.startWork("mine_ore", "minecraft:iron_ore", 1).success(), "Ore order not accepted");
        h.succeedWhen(() -> {
            h.assertTrue(lowest[0] > floor - 6, "Fell off the corner: lowest y " + (lowest[0] - floor) + " at " + companion.position());
            h.assertTrue(!companion.isGatheringTask() && !companion.isWorking(), "Work still active: " + companion.getLastTaskResult());
            h.assertTrue(h.getBlockState(ore).isAir(), "Ore still there | " + companion.getDeedsForAi());
        });
    }
}
