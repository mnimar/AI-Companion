package dev.aicompanion.gametest;

import dev.aicompanion.AICompanionMod;
import dev.aicompanion.entity.CompanionEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static dev.aicompanion.gametest.CompanionMineArena.*;

/**
 * A trip after iron alone works at iron's level, not at the diamonds' (ticket 275). The test world lies wholly below iron's real level, so each
 * scene puts that level inside its mountain.
 */
@GameTestHolder(AICompanionMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CompanionIronLevelTests {
    private static final int TIMEOUT = 12000, IRON_AT = 12, WANTED = 3;
    private static final String IRON_ONLY = "iron_only:" + WANTED;

    /** Live run 26.12: the mine went down to the diamonds and four trips after iron dug there. Now the step of iron's height is where he tunnels. */
    @GameTest(template = "marathon_cave", timeoutTicks = TIMEOUT)
    public static void aDeepMineIsTunnelledAtIronsLevelForIron(GameTestHelper h) {
        Scene s = deepMine(h);
        iron(h, s.stairs);
        start(h, s.c);
        int low = absolute(h, IRON_AT) - 1;
        h.onEachTick(() -> h.assertTrue(s.c.blockPosition().getY() >= low, "Went on down to " + rel(h, s.c.blockPosition()).toShortString()));
        h.succeedWhen(() -> got(h, s.c));
    }

    /** At the foot of his mine when the trip begins: up his own stairs to iron's level. */
    @GameTest(template = "marathon_cave", timeoutTicks = TIMEOUT)
    public static void fromTheDiamondsHeGoesUpToIronsLevel(GameTestHelper h) {
        Scene s = deepMine(h);
        iron(h, s.stairs);
        BlockPos foot = s.stairs.get(s.stairs.size() - 1);
        s.c.teleportTo(foot.getX() + .5, foot.getY(), foot.getZ() + .5);
        start(h, s.c);
        h.succeedWhen(() -> got(h, s.c));
    }

    /** The stairs below are only put aside: saved with the world, and the next trip after diamonds has them again. */
    @GameTest(template = "marathon_cave", timeoutTicks = TIMEOUT)
    public static void theNextDiamondTripHasTheDeepStairsAgain(GameTestHelper h) {
        Scene s = deepMine(h);
        iron(h, s.stairs);
        start(h, s.c);
        int deep = s.stairs.size() - 1;
        boolean[] after = {false};
        h.succeedWhen(() -> {
            if (!after[0]) {
                got(h, s.c);
                h.assertTrue(!s.c.isWorking() && !s.c.isGatheringTask(), "Still working");
                h.assertTrue(s.c.mineSite().stands().size() < deep, "Nothing put aside: " + s.c.mineSite().stands().size());
                CompoundTag tag = new CompoundTag();
                s.c.mineSite().save(tag);
                s.c.mineSite().load(tag);
                h.assertTrue(s.c.startWork("dig_for_diamonds", "", 1).success(), "Diamond mine not accepted: " + s.c.getLastTaskResult());
                after[0] = true;
            }
            h.assertTrue(s.c.mineSite().stands().size() >= deep, "The deep stairs are lost: " + s.c.mineSite().stands().size() + " of " + deep);
            h.assertTrue(count(s.c, Items.DIAMOND) >= 1, "No diamond yet: " + s.c.getLastTaskResult());
        });
    }

    /** A mine begun for iron stops at its level. */
    @GameTest(template = "marathon_cave", timeoutTicks = TIMEOUT)
    public static void aNewMineForIronStopsAtItsLevel(GameTestHelper h) {
        mountain(h);
        CompanionEntity c = rig(h);
        c.mineSite().deep().ironFeet = absolute(h, GROUND - 6);
        // In every side of the rock at that height: whichever way the entrance turns.
        for (int x = 4; x < SIZE - 4; x += 3) for (int z = 4; z < SIZE - 4; z += 3) h.getLevel().setBlock(h.absolutePos(new BlockPos(x, GROUND - 6, z)), Blocks.IRON_ORE.defaultBlockState(), 2 | 16);
        start(h, c);
        int low = absolute(h, GROUND - 6) - 1;
        h.onEachTick(() -> h.assertTrue(c.blockPosition().getY() >= low, "Went on down to " + rel(h, c.blockPosition()).toShortString()));
        h.succeedWhen(() -> got(h, c));
    }

    /** The whole mine was begun again far under iron: up, and a mine of iron's own from above. */
    @GameTest(template = "marathon_cave", timeoutTicks = TIMEOUT)
    public static void aMineBegunTooDeepIsLeftForOneUpTop(GameTestHelper h) {
        Scene s = deepMine(h);
        BlockPos foot = s.stairs.get(s.stairs.size() - 1);
        s.c.mineSite().restart(foot, net.minecraft.core.Direction.WEST);
        s.c.mineSite().buried(true);
        s.c.teleportTo(foot.getX() + .5, foot.getY(), foot.getZ() + .5);
        int level = GROUND - 1;
        s.c.mineSite().deep().ironFeet = absolute(h, level);
        start(h, s.c);
        h.succeedWhen(() -> h.assertTrue(s.c.mineSite().entrance().getY() > absolute(h, level) && s.c.mineSite().foot().getY() <= absolute(h, level) && s.c.mineSite().foot().getY() >= absolute(h, level) - 1
                && !s.c.mineSite().tunnels().isEmpty(), "No mine of iron's own yet: entrance " + rel(h, s.c.mineSite().entrance()).toShortString() + " | " + s.c.getLastTaskResult()));
    }

    private record Scene(CompanionEntity c, List<BlockPos> stairs) { }

    /** His stairs go all the way down to the diamonds; iron's level is put at {@link #IRON_AT}. */
    private static Scene deepMine(GameTestHelper h) {
        mountain(h);
        CompanionEntity c = rig(h);
        List<BlockPos> stairs = carveMine(h, c, 0);
        c.mineSite().deep().ironFeet = absolute(h, IRON_AT);
        return new Scene(c, stairs);
    }

    /** Ore beside the way the tunnels of iron's level take: the stairs go north, so west of the step of that height. */
    private static void iron(GameTestHelper h, List<BlockPos> stairs) {
        BlockPos step = stairs.stream().filter(stand -> stand.getY() == absolute(h, IRON_AT)).findFirst().orElseThrow();
        for (int k = 3; k <= 3 + WANTED; k++) h.getLevel().setBlock(step.west(k).north(), Blocks.IRON_ORE.defaultBlockState(), 2 | 16);
    }

    private static void start(GameTestHelper h, CompanionEntity c) {
        h.assertTrue(c.startWork("dig_for_diamonds", IRON_ONLY, 1).success(), "Iron trip not accepted: " + c.getLastTaskResult());
    }

    private static int absolute(GameTestHelper h, int y) { return h.absolutePos(new BlockPos(0, y, 0)).getY(); }

    private static void got(GameTestHelper h, CompanionEntity c) {
        h.assertTrue(count(c, Items.RAW_IRON) >= WANTED, "Raw iron " + count(c, Items.RAW_IRON) + " at " + rel(h, c.blockPosition()).toShortString() + " | " + c.getLastTaskResult());
    }

    private static int count(CompanionEntity c, net.minecraft.world.item.Item item) { return CompanionDiamondGoalTests.count(c, item); }
}
