package dev.aicompanion.entity;

import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A companion that died, kept with the world (not with the player, who may be offline at that moment): its UUID is never
 * waited for again, and its memory (journal of deeds, places, house) goes to the companion who comes back.
 * Kept here for the same reason: who was given up for lost (CompanionLost).
 */
final class CompanionMemorial extends SavedData {
    private static final Factory<CompanionMemorial> FACTORY = new Factory<>(CompanionMemorial::new, CompanionMemorial::load, null);
    private final Set<UUID> dead = new HashSet<>();
    private final Map<UUID, CompoundTag> memories = new HashMap<>();
    private final Map<UUID, Long> returnAt = new HashMap<>();
    /** No chunk gave him back, but nobody saw him die: he may turn up yet. */
    private final Set<UUID> lost = new HashSet<>();

    /** Where and when he fell last, and how many times in a row there; not saved, a login brings him back anyway. */
    private record Fall(GlobalPos at, long time, int inRow) { }
    private final Map<UUID, Fall> falls = new HashMap<>();
    /** A death this soon after the last one and this near it is the same fight. */
    private static final int SAME_FIGHT_TICKS = 20 * 120, SAME_PLACE = 16, DANGER = 16;

    /** Notes a death and answers with what the owner is told about the return. */
    String fell(UUID owner, GlobalPos at, long now) {
        Fall last = falls.get(owner);
        int inRow = last != null && now - last.time() <= SAME_FIGHT_TICKS && last.at().dimension() == at.dimension()
                && last.at().pos().closerThan(at.pos(), SAME_PLACE) ? last.inRow() + 1 : 1;
        falls.put(owner, new Fall(at, now, inRow));
        if (inRow == 1) return " Через " + CompanionEvents.RETURN_TICKS / 20 + " секунд он вернётся к тебе.";
        return inRow == 2 ? " Второй раз подряд там же: вернётся, когда рядом с тобой стихнет. Нужен раньше — /companion summon."
                : " Вернётся, когда там стихнет.";
    }

    /**
     * He died twice in a row in one fight and comes back with bare hands: while the player is still in it, he does not come by himself
     * (ticket 294: six deaths in a minute). An order of the player brings him all the same.
     */
    boolean holds(ServerPlayer player) {
        Fall fall = falls.get(player.getUUID());
        if (fall == null || fall.inRow() < 2 || fall.at().dimension() != player.level().dimension()
                || !fall.at().pos().closerThan(player.blockPosition(), 2 * SAME_PLACE)) return false;
        // What the player can see or is after him; a neutral one left alone and a monster behind rock are no danger.
        return !player.serverLevel().getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(DANGER),
                mob -> mob instanceof Enemy && mob.isAlive() && (mob.getTarget() == player || !(mob instanceof NeutralMob) && player.hasLineOfSight(mob))).isEmpty();
    }

    static CompanionMemorial get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "aicompanion_memorial");
    }

    boolean isDead(UUID companion) { return dead.contains(companion); }
    boolean awaitsReturn(UUID owner) { return returnAt.containsKey(owner); }
    /** Nobody saw him die. */
    boolean awaitsLost(UUID owner) { return awaitsReturn(owner) && memories.getOrDefault(owner, new CompoundTag()).getBoolean(CompanionLost.KEY); }
    boolean mayReturn(UUID owner, long now) { return returnAt.containsKey(owner) && now >= returnAt.get(owner); }
    Set<UUID> waitingOwners() { return Set.copyOf(returnAt.keySet()); }

    void died(UUID owner, UUID companion, CompoundTag memory, long returnTick) {
        dead.add(companion); awaits(owner, memory, returnTick);
    }

    void lost(UUID owner, UUID companion, CompoundTag memory, long returnTick) {
        lost.add(companion); awaits(owner, memory, returnTick);
    }

    private void awaits(UUID owner, CompoundTag memory, long returnTick) {
        memories.put(owner, memory.copy()); returnAt.put(owner, returnTick); setDirty();
    }

    Set<UUID> lost() { return Set.copyOf(lost); }

    /** Whether he was counted as lost; he is not any more, and nobody has to come back in his place. */
    boolean found(UUID owner, UUID companion) {
        if (!lost.remove(companion)) return false;
        returned(owner);
        return true;
    }

    /** The memory for the companion who comes back; the owner then no longer waits. */
    CompoundTag returned(UUID owner) {
        returnAt.remove(owner); setDirty();
        CompoundTag memory = memories.remove(owner);
        return memory == null ? new CompoundTag() : memory;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag deadList = new ListTag();
        for (UUID id : dead) deadList.add(NbtUtils.createUUID(id));
        tag.put("Dead", deadList);
        ListTag lostList = new ListTag();
        for (UUID id : lost) lostList.add(NbtUtils.createUUID(id));
        tag.put("Lost", lostList);
        ListTag waiting = new ListTag();
        for (var entry : returnAt.entrySet()) {
            CompoundTag owner = new CompoundTag();
            owner.putUUID("Owner", entry.getKey()); owner.putLong("ReturnAt", entry.getValue());
            owner.put("Memory", memories.getOrDefault(entry.getKey(), new CompoundTag()));
            waiting.add(owner);
        }
        tag.put("Waiting", waiting);
        return tag;
    }

    private static CompanionMemorial load(CompoundTag tag, HolderLookup.Provider registries) {
        CompanionMemorial memorial = new CompanionMemorial();
        for (Tag id : tag.getList("Dead", Tag.TAG_INT_ARRAY)) memorial.dead.add(NbtUtils.loadUUID(id));
        for (Tag id : tag.getList("Lost", Tag.TAG_INT_ARRAY)) memorial.lost.add(NbtUtils.loadUUID(id));
        ListTag waiting = tag.getList("Waiting", Tag.TAG_COMPOUND);
        for (int i = 0; i < waiting.size(); i++) {
            CompoundTag owner = waiting.getCompound(i);
            if (!owner.hasUUID("Owner")) continue;
            memorial.returnAt.put(owner.getUUID("Owner"), owner.getLong("ReturnAt"));
            memorial.memories.put(owner.getUUID("Owner"), owner.getCompound("Memory"));
        }
        return memorial;
    }
}
