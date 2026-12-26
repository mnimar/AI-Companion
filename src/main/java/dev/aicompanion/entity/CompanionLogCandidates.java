package dev.aicompanion.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * The logs of a wood order, found a little each tick: {@link CompanionLogSearch#find} over the whole radius with its sort took up to 90 ms of one
 * tick in a wood of logs (ticket 303). The same logs in the same order: sections are read nearest first, so the nearest ones are known long before
 * the whole radius is read, and the rest is read on the ticks after. A few sections with logs are read within one tick, as before.
 */
final class CompanionLogCandidates {
    /** The work of one tick, about a millisecond: a cell read is 1, a log kept is {@link #LOG_WORK}. */
    static final int BUDGET = 60_000;
    private static final int LOG_WORK = 16;
    /** The most the «higher than the origin» part adds to a score: find reaches 48 up. */
    private static final int MOST_UPWARD = 48 * 4;
    /** Logs of one score in find's order: by chunk, then as the cells of a section are walked. */
    private static final Comparator<BlockPos> SCAN_ORDER = Comparator.<BlockPos>comparingInt(p -> p.getX() >> 4)
            .thenComparingInt(p -> p.getZ() >> 4).thenComparingInt(BlockPos::getY).thenComparingInt(BlockPos::getX).thenComparingInt(BlockPos::getZ);

    private record Section(int cx, int cz, int index, int minScore) { }
    private record Scored(double score, int order, BlockPos pos) { }

    /** One look from one place, what CompanionLogSearch.find gives: its logs by their score from that place. */
    private static final class Layer {
        final ServerLevel level;
        final BlockPos origin;
        final TagKey<Block> tag;
        final int limit, minY, maxY;
        final List<Section> sections = new ArrayList<>();
        final List<BlockPos>[] byScore;
        final BitSet sorted = new BitSet();
        int next;

        @SuppressWarnings("unchecked")
        Layer(ServerLevel level, BlockPos origin, int radius, TagKey<Block> tag) {
            this.level = level; this.origin = origin; this.tag = tag;
            limit = Math.max(16, Math.min(CompanionEntity.MAX_SEARCH_RADIUS, radius));
            minY = Math.max(level.getMinBuildHeight(), origin.getY() - 16);
            maxY = Math.min(level.getMaxBuildHeight() - 1, origin.getY() + 48);
            byScore = (List<BlockPos>[]) new List<?>[limit * limit + 48 * 48 + MOST_UPWARD + 1];
            for (int cx = (origin.getX() - limit) >> 4; cx <= (origin.getX() + limit) >> 4; cx++) {
                for (int cz = (origin.getZ() - limit) >> 4; cz <= (origin.getZ() + limit) >> 4; cz++) {
                    var chunk = level.getChunkSource().getChunkNow(cx, cz);
                    if (chunk == null) continue;
                    long dx = gap(origin.getX(), cx << 4, (cx << 4) + 15), dz = gap(origin.getZ(), cz << 4, (cz << 4) + 15);
                    if (dx * dx + dz * dz > (long) limit * limit) continue;
                    for (int index = level.getSectionIndex(minY); index <= level.getSectionIndex(maxY); index++) {
                        var section = chunk.getSection(index);
                        if (section.hasOnlyAir() || !section.maybeHas(state -> state.is(tag))) continue;
                        int low = Math.max(level.getSectionYFromSectionIndex(index) << 4, minY);
                        int high = Math.min((level.getSectionYFromSectionIndex(index) << 4) + 15, maxY);
                        long dy = gap(origin.getY(), low, high);
                        sections.add(new Section(cx, cz, index, (int) (dx * dx + dy * dy + dz * dz) + Math.max(0, low - origin.getY()) * 4));
                    }
                }
            }
            sections.sort(Comparator.comparingInt(Section::minScore));
        }

        private static int gap(int from, int low, int high) { return from < low ? low - from : from > high ? from - high : 0; }

        boolean unread() { return next < sections.size(); }
        /** Whether this look already has that log. */
        boolean has(BlockPos pos) {
            long dx = pos.getX() - origin.getX(), dy = pos.getY() - origin.getY(), dz = pos.getZ() - origin.getZ();
            if (dx * dx + dz * dz > (long) limit * limit || pos.getY() < minY || pos.getY() > maxY) return false;
            List<BlockPos> logs = byScore[score(dx, dy, dz)];
            return logs != null && logs.contains(pos);
        }
        /** find's order: the nearer, and the lower of two as near. */
        static int score(long dx, long dy, long dz) { return (int) (dx * dx + dy * dy + dz * dz + Math.max(0, dy) * 4); }
        /** Every log with a lower score than this is known. */
        int frontier() { return unread() ? sections.get(next).minScore() : Integer.MAX_VALUE; }
    }

    private final List<Layer> layers = new ArrayList<>();
    private int left = BUDGET;

    void newTick() { left = BUDGET; }
    /** Other work of the same search (a tree walked log by log) comes out of the same tick. */
    void spend(int work) { left -= work; }
    boolean spent() { return left <= 0; }

    /** One more look, from here; what an earlier one found stays first. */
    void search(ServerLevel level, BlockPos origin, int radius, TagKey<Block> tag) { layers.add(new Layer(level, origin.immutable(), radius, tag)); }

    /** Reads on while the tick's work lasts. */
    void advance() {
        for (Layer layer : layers) while (layer.unread() && left > 0) read(layer);
    }

    /** The logs known by now. */
    void forEach(Consumer<BlockPos> action) {
        for (Layer layer : layers) for (List<BlockPos> logs : layer.byScore) if (logs != null) logs.forEach(action);
    }

    private void read(Layer layer) {
        Section at = layer.sections.get(layer.next++);
        var chunk = layer.level.getChunkSource().getChunkNow(at.cx(), at.cz());
        if (chunk == null) return;
        var section = chunk.getSection(at.index());
        BlockPos origin = layer.origin;
        int bottom = layer.level.getSectionYFromSectionIndex(at.index()) << 4;
        int low = Math.max(bottom, layer.minY), high = Math.min(bottom + 15, layer.maxY);
        for (int y = low; y <= high; y++) {
            for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
                int worldX = (at.cx() << 4) + x, worldZ = (at.cz() << 4) + z;
                long dx = worldX - origin.getX(), dz = worldZ - origin.getZ();
                if (dx * dx + dz * dz > (long) layer.limit * layer.limit || !section.getBlockState(x, y & 15, z).is(layer.tag)) continue;
                BlockPos pos = new BlockPos(worldX, y, worldZ);
                left -= LOG_WORK;
                if (seen(layer, pos)) continue;
                int score = Layer.score(dx, y - origin.getY(), dz);
                if (layer.byScore[score] == null) layer.byScore[score] = new ArrayList<>(2);
                layer.byScore[score].add(pos);
            }
        }
        int cells = (high - low + 1) * 256;
        left -= cells;
        CompanionLogSearch.cellsRead += cells;
    }

    /** A later look adds only what the earlier ones, all read to the end by then, did not have. */
    private boolean seen(Layer layer, BlockPos pos) {
        for (Layer earlier : layers) {
            if (earlier == layer) return false;
            if (earlier.has(pos)) return true;
        }
        return false;
    }

    /**
     * The {@code count} best logs that are {@code ok}, scored from where he is; equal scores keep the order they were looked up in.
     * Null: the tick's work ran out before they were known, asked again next tick. {@code gone} ones are never asked about again.
     */
    List<BlockPos> nearest(BlockPos from, double fromY, Predicate<BlockPos> gone, Predicate<BlockPos> ok, int count) {
        PriorityQueue<Scored> best = new PriorityQueue<>(Comparator.<Scored>comparingDouble(Scored::score).thenComparingInt(Scored::order).reversed());
        int order = 0;
        for (Layer layer : layers) {
            double moved = Math.sqrt(layer.origin.distSqr(from));
            for (int score = 0; score < layer.byScore.length; score++) {
                if (best.size() == count) {
                    // No log of this score or a higher one can be nearer to him than the worst of the best: of its score at most
                    // 4 × its height over the origin is not distance, and that height is no more than the distance.
                    double away = Math.max(Math.sqrt(Math.max(0, score - MOST_UPWARD)), Math.sqrt(score + 4) - 2);
                    double reach = Math.max(0, away - moved);
                    if (reach * reach >= best.peek().score() + 1e-6) break;
                }
                while (score >= layer.frontier()) {
                    if (left <= 0) return null;
                    read(layer);
                }
                List<BlockPos> logs = layer.byScore[score];
                if (logs == null) continue;
                if (!layer.sorted.get(score)) { logs.sort(SCAN_ORDER); layer.sorted.set(score); }
                logs.removeIf(gone);
                for (BlockPos pos : logs) {
                    if (!ok.test(pos)) continue;
                    double now = pos.distSqr(from) + Math.max(0, pos.getY() - fromY) * 4;
                    order++;
                    if (best.size() == count && now >= best.peek().score()) continue;
                    best.add(new Scored(now, order, pos));
                    if (best.size() > count) best.poll();
                }
            }
        }
        return best.stream().sorted(best.comparator().reversed()).map(Scored::pos).toList();
    }
}
