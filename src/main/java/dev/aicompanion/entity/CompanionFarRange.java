package dev.aicompanion.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.pathfinder.Path;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * A goal's search that finds nothing near goes on farther, as a player does: for food (game 26.12: the herds round the home were eaten and
 * the goal stood) and for wood (runs of 26.12: eleven logs in all the country round, and the goal stood). Towards where he has not looked
 * yet, as far as {@link #LIMIT} from where he began, by day and under the sky, and back again. What he sees on the way is judged by the
 * ordinary rules of the order that searches.
 */
public final class CompanionFarRange {
    /** How far from where the search began he walks; he sees 32 to 64 blocks past that. */
    static final int LIMIT = 128;
    /** A way is worth taking if a route of this long gets at least this far; two walks: one out, one the other way. */
    private static final int PROBE = 32, ADVANCE = 24, WALKS = 2, ARRIVED = 8, NEAR_HOME = 32;
    private static final int SPENT_TICKS = 20 * 60 * 10, SAME_HUNT_TICKS = 20 * 60 * 5;
    private final CompanionWork w;
    /** The order's own conditions, the one for setting out apart (asked only then), and his words. */
    private final BooleanSupplier eligible, mayLeave;
    private final String leaving, homeward;
    private final Supplier<String> outward;
    /** Where the search began and the walk under way; {@code back}: he is on his way home to it. */
    private BlockPos origin, target;
    private boolean back, lost;
    private int walks;
    private long task = -1, seen;
    /** Where walks went and found nothing, and where a hunt last gave the whole range up. Not saved: a reload looks anew. */
    private final List<BlockPos> looked = new ArrayList<>();
    private BlockPos spentAt;
    private long spentUntil;
    /** The farthest he got from where the search began, and whether the night kept him from setting out (the goal then waits). */
    private int reached;
    private boolean night;
    /** «За едой и деревом уходит дальше». */
    private boolean on = true;

    CompanionFarRange(CompanionWork w, BooleanSupplier eligible, BooleanSupplier mayLeave, String leaving, Supplier<String> outward, String homeward) {
        this.w = w; this.eligible = eligible; this.mayLeave = mayLeave; this.leaving = leaving; this.outward = outward; this.homeward = homeward;
    }

    /** One switch for both searches. */
    public static void setOn(CompanionEntity companion, boolean on) { companion.work.hunting.range().on = on; companion.gathering.range().on = on; }

    /** Only a long goal's search, and only while he would not freeze out there with «Работа вдали» off. */
    private boolean applies(ServerLevel level) {
        return on && eligible.getAsBoolean() && !w.owner.autonomy().running() && level.dimension() == Level.OVERWORLD
                && CompanionAgenda.running(w.owner.getOwnerId()) && CompanionErrand.holdsChunks(w.owner, level);
    }

    /** A search cut short by a fight and begun again keeps its start and its walks: the limit is not measured anew from where it was cut. */
    private void sync(ServerLevel level) {
        // An order of the player, a deed of his own and another world are no part of the goal's walk: nothing is kept for them.
        if (!applies(level)) {
            origin = target = null; back = lost = false; walks = 0;
            return;
        }
        // Taken far from where it began (by the player, by a death): that place is no longer his to go back to.
        if (origin != null && flat(origin, w.owner.blockPosition()) > 2 * LIMIT) { origin = target = null; walks = 0; }
        long now = level.getGameTime();
        if (task != w.taskId) {
            task = w.taskId; target = null; back = lost = false;
            if (now - seen > SAME_HUNT_TICKS) origin = null;
            if (origin == null) walks = 0;
        }
        seen = now;
    }

    /** First thing of the order's tick: the walk out or home. True while it takes the tick. {@code sighted} ends the walk out: what he looks for is in sight. */
    boolean walking(ServerLevel level, BooleanSupplier sighted) {
        sync(level);
        if (origin == null) return false;
        if (target != null) {
            if (level.getGameTime() % 20 == 0 && sighted.getAsBoolean()) {
                target = null; w.owner.travel().reset();
                return false;
            }
            if (!level.isNight() && step(target)) return true;
            // A walk the night cut short is still to be taken.
            if (!level.isNight()) looked.add(target);
            target = null; w.owner.travel().reset();
            return false;
        }
        return back && goHome();
    }

    /** The order has what it wanted: true while he walks back to where the search began. */
    boolean home() {
        if (origin == null) return false;
        boolean going = goHome();
        if (!going) { origin = null; walks = 0; }
        return going;
    }

    /** Nothing to be had where he stands: true when he goes on (or home) instead of ending the order. */
    boolean farther(ServerLevel level) {
        sync(level);
        if (!applies(level) || !mayLeave.getAsBoolean()) return false;
        // A night is no search: by day the ways are asked anew.
        if (level.isNight()) { walks = 0; spentUntil = 0; this.night |= nearTheSky(level); }
        if (origin == null) {
            if (spentAt != null && level.getGameTime() < spentUntil && flat(spentAt, w.owner.blockPosition()) < LIMIT) return false;
            // What was looked at is forgotten with the search that gave it up.
            if (spentUntil != 0 && level.getGameTime() >= spentUntil) looked.clear();
            origin = w.owner.blockPosition(); walks = 0; reached = 0; lost = false;
        }
        if (!level.isNight() && nearTheSky(level)) {
            while (walks < WALKS) {
                BlockPos to = choose(level);
                if (to == BUSY) return true;
                if (to == null) break;
                if (walks++ == 0) w.owner.autonomySay(leaving);
                target = to;
                return true;
            }
        }
        if (walks > 0) { spentAt = origin; spentUntil = level.getGameTime() + SPENT_TICKS; }
        boolean going = goHome();
        // The search is over: the next one starts where he then stands, not where this one did.
        if (!going) origin = null;
        return going;
    }

    /** Under the sky, or under a roof or a shallow overhang: the route out is judged by the search. Not from down a cave. */
    private boolean nearTheSky(ServerLevel level) {
        BlockPos head = w.owner.blockPosition().above();
        return CompanionExpeditionRecord.underSky(level, head) || level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, head.getX(), head.getZ()) - head.getY() <= 6;
    }

    /** The tail of the report of a search that found nothing: whether he went to look farther. */
    String note() { return walks > 0 ? " Ходил и подальше." : ""; }

    /** As {@link #note}, with how far he got; also while a search given up not long ago is not repeated. */
    String farNote(ServerLevel level) {
        boolean gaveUp = spentAt != null && level.getGameTime() < spentUntil && flat(spentAt, w.owner.blockPosition()) < LIMIT;
        return applies(level) && (walks > 0 || gaveUp) ? " Ходил искать и подальше, отходил на " + reached + " блоков." : "";
    }

    void newStep() { night = false; }

    /** The night kept him from looking farther in this step of the goal. */
    boolean heldByNight() { return night; }

    private boolean goHome() {
        if (lost || flat(origin, w.owner.blockPosition()) <= NEAR_HOME) { back = false; return false; }
        // What he got still lies where it fell: it is picked up first.
        if (w.owner.hasPendingLoot()) return true;
        back = true;
        if (step(origin)) return true;
        lost = flat(origin, w.owner.blockPosition()) > NEAR_HOME;
        back = false; w.owner.travel().reset();
        return false;
    }

    /** One tick of the walk, run by the order's own clocks; false once there or given up. */
    private boolean step(BlockPos to) {
        if (flat(to, w.owner.blockPosition()) <= ARRIVED) return false;
        w.progressed();
        w.orderProgressTime = w.owner.level().getGameTime();
        if (!back) reached = Math.max(reached, (int) flat(origin, w.owner.blockPosition()));
        w.owner.workStatus(back ? homeward : outward.get());
        return w.route.legs(to, ARRIVED) == CompanionTravel.Step.WALKING;
    }

    private static final BlockPos BUSY = new BlockPos(0, Integer.MIN_VALUE / 2, 0);
    private static final int[][] WAYS = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}, {1, 1}, {-1, 1}, {-1, -1}, {1, -1}};

    /** The end of the walk in the direction he has looked least, the one a route gets anywhere in; null when no way leads off. */
    private BlockPos choose(ServerLevel level) {
        if (!(w.owner.getNavigation() instanceof CompanionNavigation nav)) return null;
        List<BlockPos> ends = new ArrayList<>();
        for (int[] way : WAYS) {
            double scale = LIMIT / Math.hypot(way[0], way[1]);
            ends.add(origin.offset((int) Math.round(way[0] * scale), 0, (int) Math.round(way[1] * scale)));
        }
        // A stable sort: with nothing looked at yet they go as listed.
        ends.sort(Comparator.comparingDouble((BlockPos end) -> -looked.stream().mapToDouble(old -> flat(old, end)).min().orElse(1e9)));
        BlockPos from = w.owner.blockPosition();
        for (BlockPos end : ends) {
            double far = flat(from, end);
            if (far < ADVANCE || looked.stream().anyMatch(old -> flat(old, end) < 16)) continue;
            int x = from.getX() + (int) Math.round((end.getX() - from.getX()) * PROBE / far), z = from.getZ() + (int) Math.round((end.getZ() - from.getZ()) * PROBE / far);
            if (!level.hasChunk(x >> 4, z >> 4)) continue;
            Path path = nav.search(Set.of(new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z)), 1);
            if (path == CompanionNavigation.BUSY) return BUSY;
            if (path != null && path.getEndNode() != null && flat(from, path.getEndNode().asBlockPos()) >= ADVANCE) return end;
            looked.add(end);
        }
        return null;
    }

    private static double flat(BlockPos a, BlockPos b) { return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ()); }
}
