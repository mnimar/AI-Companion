package dev.aicompanion.entity;

import dev.aicompanion.AICompanionMod;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

/** Windows of glass made by himself (ticket 71): the plank house is built but for them, and they are what an order still does. */
@GameTestHolder(AICompanionMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CompanionHouseWindowsTests {
    private static final BlockPos BASE = new BlockPos(14, 2, 14);

    /** Flat dirt, him with his tools, fuel and a furnace in the bag and a bench by him; {@code sand}: a patch of it lies to the north-west. */
    private static CompanionEntity arena(GameTestHelper h, boolean sand) {
        for (int x = 0; x < 32; x++) for (int z = 0; z < 32; z++) {
            h.setBlock(new BlockPos(x, 0, z), Blocks.BEDROCK); h.setBlock(new BlockPos(x, 1, z), Blocks.DIRT);
            for (int y = 2; y < 14; y++) h.setBlock(new BlockPos(x, y, z), Blocks.AIR);
        }
        if (sand) for (int x = 7; x < 11; x++) for (int z = 7; z < 11; z++) h.setBlock(new BlockPos(x, 1, z), Blocks.SAND);
        CompanionEntity oleg = h.spawn(AICompanionMod.COMPANION.get(), 12, 2, 12);
        ServerPlayer player = h.makeMockServerPlayerInLevel();
        BlockPos stand = h.absolutePos(new BlockPos(20, 2, 8));
        player.teleportTo(stand.getX() + .5, stand.getY(), stand.getZ() + .5);
        oleg.setOwnerId(player.getUUID()); player.getPersistentData().putUUID("aicompanion:canonical_companion", oleg.getUUID());
        CompanionEvents.getOwnedCompanion(player); oleg.setSearchRadius(12); oleg.setFollowing(false);
        int slot = oleg.getContainerSize();
        for (Item item : List.of(Items.IRON_SHOVEL, Items.IRON_PICKAXE, Items.IRON_AXE, Items.FURNACE, Items.FURNACE)) oleg.setItem(--slot, new ItemStack(item));
        oleg.setItem(--slot, new ItemStack(Items.COAL, 8));
        h.setBlock(new BlockPos(11, 2, 14), Blocks.CRAFTING_TABLE);
        return oleg;
    }

    private static CompoundTag record(GameTestHelper h, long[] placed) {
        CompoundTag data = new CompoundTag();
        data.putLong("Base", h.absolutePos(BASE).asLong());
        data.putString("Wood", "oak");
        data.putString("Dimension", h.getLevel().dimension().location().toString());
        data.putLongArray("Placed", placed);
        CompoundTag tag = new CompoundTag(); tag.put("SmallHouse", data);
        return tag;
    }

    /** All the blocks of the house stand and he knows where it is; an order for it has only the windows left. */
    private static void built(GameTestHelper h, CompanionEntity oleg) {
        var level = h.getLevel();
        for (var step : CompanionPlankHouse.blueprint(h.absolutePos(BASE), "oak")) {
            level.setBlock(step.pos(), step.state(), 2 | 16);
            if (step.second() != null) level.setBlock(step.second(), step.secondState(), 2 | 16);
        }
        oleg.work.house.load(record(h, new long[0]));
    }

    private static List<BlockPos> windows(GameTestHelper h) { return CompanionPlankHouse.windows(h.absolutePos(BASE)); }
    private static int panes(GameTestHelper h) { return (int) windows(h).stream().filter(pos -> h.getLevel().getBlockState(pos).is(Blocks.GLASS_PANE)).count(); }
    private static int sandLeft(GameTestHelper h) {
        int left = 0;
        for (int x = 0; x < 32; x++) for (int z = 0; z < 32; z++) if (h.getBlockState(new BlockPos(x, 1, z)).is(Blocks.SAND)) left++;
        return left;
    }
    private static int carried(CompanionEntity oleg, Item item) { return CompanionBuildSummary.carried(oleg, item); }
    private static void order(GameTestHelper h, CompanionEntity oleg, String item) {
        var answer = oleg.startWork("build_house", item, 1);
        h.assertTrue(answer.success(), "Order refused: " + answer.message());
    }
    private static String said(CompanionEntity oleg) { return oleg.getLastTaskResult(); }
    private static void done(GameTestHelper h, CompanionEntity oleg) {
        h.assertTrue(!oleg.hasActiveWorkOrder(), "Still at work: " + said(oleg));
        h.assertTrue(said(oleg).contains("Дом готов"), "The house is not reported done: " + said(oleg));
    }

    @GameTest(template = "tall_tree", timeoutTicks = 3600)
    public static void withSandNearTheHouseGetsItsPanesAfterTheRest(GameTestHelper h) {
        CompanionEntity oleg = arena(h, true);
        built(h, oleg);
        order(h, oleg, "");
        h.succeedWhen(() -> {
            done(h, oleg);
            h.assertTrue(panes(h) == 3, "Panes in " + panes(h) + " windows: " + said(oleg));
            var back = h.getLevel().getBlockState(windows(h).get(0));
            var side = h.getLevel().getBlockState(windows(h).get(1));
            h.assertTrue(back.getValue(IronBarsBlock.EAST) && back.getValue(IronBarsBlock.WEST) && side.getValue(IronBarsBlock.NORTH) && side.getValue(IronBarsBlock.SOUTH),
                    "A pane does not join the wall: " + back + " " + side);
            h.assertTrue(carried(oleg, Items.GLASS_PANE) == 13, "Panes left in the bag: " + carried(oleg, Items.GLASS_PANE));
            h.assertTrue(!said(oleg).contains("пустыми"), "He speaks of empty windows: " + said(oleg));
        });
    }

    @GameTest(template = "tall_tree", timeoutTicks = 1200)
    public static void withNoSandTheHouseIsDoneAndOneLineSaysWhy(GameTestHelper h) {
        CompanionEntity oleg = arena(h, false);
        built(h, oleg);
        order(h, oleg, "");
        h.succeedWhen(() -> {
            done(h, oleg);
            h.assertTrue(panes(h) == 0, "Panes from nowhere");
            String text = said(oleg);
            h.assertTrue(text.contains("Окна остались пустыми: 3") && text.contains("не нашёл песка"), "No reason: " + text);
            h.assertTrue(text.indexOf("песк") == text.lastIndexOf("песк"), "Said twice: " + text);
            h.assertTrue(!oleg.work.house.unfinished(), "The house waits for another try");
            h.assertTrue(oleg.startWork("build_house", "resume", 1).message().contains("Нечего достраивать"), "«Дострой» reopens a done house");
        });
    }

    @GameTest(template = "tall_tree", timeoutTicks = 800)
    public static void panesInTheBagAreSetAndNothingIsDug(GameTestHelper h) {
        CompanionEntity oleg = arena(h, true);
        built(h, oleg);
        oleg.setItem(0, new ItemStack(Items.GLASS_PANE, 5));
        order(h, oleg, "");
        h.succeedWhen(() -> {
            done(h, oleg);
            h.assertTrue(panes(h) == 3 && carried(oleg, Items.GLASS_PANE) == 2, "Panes set " + panes(h) + ", left " + carried(oleg, Items.GLASS_PANE));
            h.assertTrue(sandLeft(h) == 16, "Sand dug: " + (16 - sandLeft(h)));
        });
    }

    @GameTest(template = "tall_tree", timeoutTicks = 800)
    public static void panesAreTakenFromAChestByTheHouse(GameTestHelper h) {
        CompanionEntity oleg = arena(h, true);
        built(h, oleg);
        BlockPos at = new BlockPos(16, 2, 9);
        h.setBlock(at, Blocks.CHEST);
        var chest = (ChestBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(at));
        chest.setItem(0, new ItemStack(Items.GLASS_PANE, 8));
        order(h, oleg, "");
        h.succeedWhen(() -> {
            done(h, oleg);
            h.assertTrue(panes(h) == 3, "Panes in " + panes(h) + " windows: " + said(oleg));
            h.assertTrue(chest.getItem(0).getCount() == 5 && sandLeft(h) == 16, "Chest " + chest.getItem(0) + ", sand " + sandLeft(h));
        });
    }

    @GameTest(template = "tall_tree", timeoutTicks = 800)
    public static void thePlayersGlassInAWindowStays(GameTestHelper h) {
        CompanionEntity oleg = arena(h, true);
        built(h, oleg);
        h.getLevel().setBlockAndUpdate(windows(h).get(0), Blocks.GLASS.defaultBlockState());
        oleg.setItem(0, new ItemStack(Items.GLASS_PANE, 3));
        order(h, oleg, "");
        h.succeedWhen(() -> {
            done(h, oleg);
            h.assertTrue(h.getLevel().getBlockState(windows(h).get(0)).is(Blocks.GLASS), "The player's glass is gone");
            h.assertTrue(panes(h) == 2 && carried(oleg, Items.GLASS_PANE) == 1, "Panes set " + panes(h) + ", left " + carried(oleg, Items.GLASS_PANE));
        });
    }

    /** «Стоп» after the first pane: «дострой» sets the other two from the bag, and not a pane is lost or made again. */
    @GameTest(template = "tall_tree", timeoutTicks = 3600)
    public static void stoppedBetweenPanesHeGoesOnWithTheRest(GameTestHelper h) {
        CompanionEntity oleg = arena(h, true);
        built(h, oleg);
        order(h, oleg, "");
        boolean[] stopped = {false};
        int[] sand = {0};
        h.onEachTick(() -> {
            if (stopped[0] || panes(h) != 1) return;
            stopped[0] = true; sand[0] = sandLeft(h);
            oleg.stopGathering();
            h.assertTrue(!oleg.hasActiveWorkOrder() && oleg.work.house.unfinished(), "Nothing left to go on with");
            order(h, oleg, "resume");
        });
        h.succeedWhen(() -> {
            h.assertTrue(stopped[0], "Not stopped yet");
            done(h, oleg);
            h.assertTrue(panes(h) == 3 && carried(oleg, Items.GLASS_PANE) == 13, "Panes set " + panes(h) + ", left " + carried(oleg, Items.GLASS_PANE));
            h.assertTrue(sandLeft(h) == sand[0], "He dug again");
        });
    }

    /** «Стоп» while the sand is in the furnace: the order «построй дом» again finishes the windows, and every block of sand is somewhere. */
    @GameTest(template = "tall_tree", timeoutTicks = 4800)
    public static void stoppedWhileTheSandSmeltsNoSandIsLost(GameTestHelper h) {
        CompanionEntity oleg = arena(h, true);
        built(h, oleg);
        order(h, oleg, "");
        boolean[] stopped = {false};
        h.onEachTick(() -> {
            if (stopped[0] || inFurnaces(h, Items.SAND) == 0) return;
            stopped[0] = true;
            oleg.stopGathering();
            order(h, oleg, "");
        });
        h.succeedWhen(() -> {
            h.assertTrue(stopped[0], "Not stopped yet");
            done(h, oleg);
            h.assertTrue(panes(h) == 3, "Panes in " + panes(h) + " windows: " + said(oleg));
            int made = (panes(h) + carried(oleg, Items.GLASS_PANE)) / 16 * 6;
            int sand = carried(oleg, Items.SAND) + inFurnaces(h, Items.SAND) + carried(oleg, Items.GLASS) + inFurnaces(h, Items.GLASS) + made;
            h.assertTrue(sand == 16 - sandLeft(h), "Dug " + (16 - sandLeft(h)) + ", found " + sand);
        });
    }

    private static int inFurnaces(GameTestHelper h, Item item) {
        int count = 0;
        for (int x = 0; x < 32; x++) for (int z = 0; z < 32; z++) for (int y = 2; y < 4; y++)
            if (h.getLevel().getBlockEntity(h.absolutePos(new BlockPos(x, y, z))) instanceof AbstractFurnaceBlockEntity furnace)
                for (int slot = 0; slot < 3; slot++) if (furnace.getItem(slot).is(item)) count += furnace.getItem(slot).getCount();
        return count;
    }

    /** A save from before the windows: the finished house is not taken up again for its empty windows. */
    @GameTest(template = "tall_tree")
    public static void aHouseOfAnOldSaveIsNotReopenedForItsWindows(GameTestHelper h) {
        CompanionEntity oleg = arena(h, true);
        built(h, oleg);
        var all = new java.util.BitSet();
        all.set(0, CompanionPlankHouse.blueprint(h.absolutePos(BASE), "oak").size());
        oleg.work.house.load(record(h, all.toLongArray()));
        h.assertTrue(!oleg.work.house.unfinished(), "The old house is unfinished");
        h.assertTrue(oleg.startWork("build_house", "resume", 1).message().contains("Нечего достраивать"), "«Дострой» reopens it");
        h.assertTrue(oleg.startWork("build_house", "", 1).message().contains("уже стоит"), "A second order reopens it");
        h.succeed();
    }

    @GameTest(template = "tall_tree", timeoutTicks = 800)
    public static void withTheSwitchOffTheWindowsStayEmptyAsBefore(GameTestHelper h) {
        CompanionEntity oleg = arena(h, true);
        built(h, oleg);
        oleg.setItem(0, new ItemStack(Items.GLASS_PANE, 3));
        CompanionBuildPlans.makeGlass(oleg, false);
        order(h, oleg, "");
        var lacking = new CompanionHouseMaterials(oleg).next(h.getLevel(), java.util.Map.of(Items.GLASS, 2)).lacking();
        h.assertTrue(lacking.containsKey(Items.GLASS), "Glass is still made with the switch off");
        h.succeedWhen(() -> {
            done(h, oleg);
            h.assertTrue(panes(h) == 0 && carried(oleg, Items.GLASS_PANE) == 3 && sandLeft(h) == 16, "The windows were touched");
            h.assertTrue(!said(oleg).contains("пустыми"), "He speaks of windows: " + said(oleg));
        });
    }

    /** The compact house of the village stands but for its panes, and there are none: he makes them of the sand near by. */
    @GameTest(template = "tall_tree", timeoutTicks = 4800)
    public static void aVillageBuildingMakesItsOwnPanes(GameTestHelper h) {
        CompanionEntity oleg = arena(h, true);
        var level = h.getLevel();
        var building = CompanionVillageBuildings.find("компактный дом");
        var read = CompanionTemplates.load(level, building, Rotation.NONE);
        BlockPos corner = h.absolutePos(new BlockPos(14, 1, 14));
        var materials = new CompanionHouseMaterials(oleg);
        List<BlockPos> wanted = new java.util.ArrayList<>();
        for (var cell : read.cells()) {
            var step = new CompanionHouse.Step(corner.offset(cell.rel()), materials.adapt(cell.state()), cell.stage());
            if (step.item() == Items.GLASS_PANE) { wanted.add(step.pos()); continue; }
            level.setBlock(step.pos(), step.state(), 2 | 16);
            if (step.second() != null) level.setBlock(step.second(), step.secondState(), 2 | 16);
        }
        h.assertTrue(!wanted.isEmpty(), "The building has no panes");
        CompoundTag data = new CompoundTag();
        data.putString("Building", building.name()); data.putLong("Base", corner.asLong()); data.putInt("Total", read.cells().size());
        data.putString("Dimension", level.dimension().location().toString()); data.put("Woods", new CompoundTag());
        CompoundTag tag = new CompoundTag(); tag.put(CompanionHouse.TEMPLATE_KEY, data);
        oleg.work.templateHouse.load(tag);
        order(h, oleg, building.name());
        h.succeedWhen(() -> {
            h.assertTrue(!oleg.hasActiveWorkOrder() && said(oleg).contains("Построил: "), "Not built yet: " + said(oleg));
            for (BlockPos pos : wanted) h.assertTrue(level.getBlockState(pos).is(Blocks.GLASS_PANE), "No pane at " + pos);
        });
    }
}
