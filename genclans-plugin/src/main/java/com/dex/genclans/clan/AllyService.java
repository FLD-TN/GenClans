package com.dex.genclans.clan;

import com.dex.genclans.api.event.ClanAllyChangeEvent;
import com.dex.genclans.config.GenSettings;
import com.dex.genclans.history.HistoryType;
import com.dex.genclans.storage.Database;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Alliances between clans (GenClans 0.1.0): a Minh Chủ / Phó Bang sends a request to another clan, a Minh Chủ /
 * Phó Bang of that clan accepts it. Each clan has at most {@code ally.max} allies. Main thread only.
 */
public final class AllyService {

    public enum Result {
        OK, NOT_IN_CLAN, NO_PERMISSION, UNKNOWN_CLAN, SAME_CLAN, ALREADY_ALLY, SELF_FULL, TARGET_FULL,
        ALREADY_REQUESTED, NO_REQUEST, NOT_ALLY,
        /** The target had already asked us: the request was accepted instead. */
        ACCEPTED_THEIRS
    }

    private final ClanManager manager;
    private final Database db;
    private final Supplier<GenSettings> settings;
    private final LongSupplier clock;
    private final Consumer<ClanAllyChangeEvent> events;
    /** target clan -> (requesting clan -> expiry, epoch ms), in request order. */
    private final Map<UUID, LinkedHashMap<UUID, Long>> requests = new HashMap<>();

    public AllyService(ClanManager manager, Database db, Supplier<GenSettings> settings, LongSupplier clock,
                       Consumer<ClanAllyChangeEvent> events) {
        this.manager = manager;
        this.db = db;
        this.settings = settings;
        this.clock = clock;
        this.events = events;
    }

    private ClanData managedClan(UUID actor) {
        ClanData clan = manager.of(actor);
        return clan != null && manager.can(clan, actor, RolePermission.MANAGE_ALLIES) ? clan : null;
    }

    private Result check(UUID actor) {
        ClanData clan = manager.of(actor);
        if (clan == null) return Result.NOT_IN_CLAN;
        return manager.can(clan, actor, RolePermission.MANAGE_ALLIES) ? Result.OK : Result.NO_PERMISSION;
    }

    private boolean full(ClanData clan) {
        return clan.allies().size() >= settings.get().allyMax();
    }

    /** {@code actor}'s clan asks {@code target} to become allies. */
    public Result request(UUID actor, ClanData target) {
        Result r = check(actor);
        if (r != Result.OK) return r;
        ClanData own = manager.of(actor);
        if (target == null) return Result.UNKNOWN_CLAN;
        if (target.uuid().equals(own.uuid())) return Result.SAME_CLAN;
        if (own.allies().contains(target.uuid())) return Result.ALREADY_ALLY;
        if (full(own)) return Result.SELF_FULL;
        if (full(target)) return Result.TARGET_FULL;
        if (pending(own.uuid(), target.uuid())) {
            // they asked first: asking back means yes
            Result accepted = accept(actor, target);
            return accepted == Result.OK ? Result.ACCEPTED_THEIRS : accepted;
        }
        if (pending(target.uuid(), own.uuid())) return Result.ALREADY_REQUESTED;
        long expiry = clock.getAsLong() + settings.get().allyRequestSeconds() * 1000L;
        requests.computeIfAbsent(target.uuid(), k -> new LinkedHashMap<>()).put(own.uuid(), expiry);
        return Result.OK;
    }

    /** Whether {@code from} has a request waiting at {@code to}. */
    public boolean pending(UUID to, UUID from) {
        Map<UUID, Long> in = requests.get(to);
        if (in == null) return false;
        Long expiry = in.get(from);
        return expiry != null && expiry > clock.getAsLong();
    }

    /** Clans asking {@code clan} to become allies, oldest first. */
    public List<UUID> incoming(UUID clan) {
        expire();
        Map<UUID, Long> in = requests.get(clan);
        return in == null ? List.of() : new ArrayList<>(in.keySet());
    }

    /** Seconds before the request of {@code from} at {@code to} expires (0 when none). */
    public long secondsLeft(UUID to, UUID from) {
        Map<UUID, Long> in = requests.get(to);
        Long expiry = in == null ? null : in.get(from);
        return expiry == null ? 0 : Math.max(0, (expiry - clock.getAsLong()) / 1000);
    }

    /** {@code actor}'s clan accepts the request of {@code from}. */
    public Result accept(UUID actor, ClanData from) {
        Result r = check(actor);
        if (r != Result.OK) return r;
        ClanData own = managedClan(actor);
        if (from == null) return Result.UNKNOWN_CLAN;
        if (!pending(own.uuid(), from.uuid())) return Result.NO_REQUEST;
        if (own.allies().contains(from.uuid())) {
            dropRequest(own.uuid(), from.uuid());
            return Result.ALREADY_ALLY;
        }
        if (full(own)) return Result.SELF_FULL;
        if (full(from)) return Result.TARGET_FULL;
        dropRequest(own.uuid(), from.uuid());
        dropRequest(from.uuid(), own.uuid());
        own.allies().add(from.uuid());
        from.allies().add(own.uuid());
        db.saveAlly(own.uuid(), from.uuid(), clock.getAsLong());
        manager.history().record(own.uuid(), HistoryType.ALLY_ADD, actor, null, null, 0, from.name().raw());
        manager.history().record(from.uuid(), HistoryType.ALLY_ADD, actor, null, null, 0, own.name().raw());
        events.accept(new ClanAllyChangeEvent(manager.publish(own), from.uuid(), true));
        events.accept(new ClanAllyChangeEvent(manager.publish(from), own.uuid(), true));
        return Result.OK;
    }

    /** {@code actor}'s clan turns down the request of {@code from}. */
    public Result deny(UUID actor, ClanData from) {
        Result r = check(actor);
        if (r != Result.OK) return r;
        ClanData own = managedClan(actor);
        if (from == null) return Result.UNKNOWN_CLAN;
        if (!pending(own.uuid(), from.uuid())) return Result.NO_REQUEST;
        dropRequest(own.uuid(), from.uuid());
        return Result.OK;
    }

    /** {@code actor}'s clan ends the alliance with {@code other}. */
    public Result remove(UUID actor, ClanData other) {
        Result r = check(actor);
        if (r != Result.OK) return r;
        ClanData own = managedClan(actor);
        if (other == null) return Result.UNKNOWN_CLAN;
        if (!own.allies().contains(other.uuid())) return Result.NOT_ALLY;
        own.allies().remove(other.uuid());
        other.allies().remove(own.uuid());
        db.deleteAlly(own.uuid(), other.uuid());
        manager.history().record(own.uuid(), HistoryType.ALLY_REMOVE, actor, null, null, 0, other.name().raw());
        manager.history().record(other.uuid(), HistoryType.ALLY_REMOVE, actor, null, null, 1, own.name().raw());
        events.accept(new ClanAllyChangeEvent(manager.publish(own), other.uuid(), false));
        events.accept(new ClanAllyChangeEvent(manager.publish(other), own.uuid(), false));
        return Result.OK;
    }

    /**
     * A clan was disbanded: its allies lose it (the database rows go with the clan) and its requests are dropped.
     * The disbanded clan's own data is already gone.
     */
    public void forget(UUID disbanded, java.util.Collection<UUID> formerAllies) {
        requests.remove(disbanded);
        for (Map<UUID, Long> in : requests.values()) in.remove(disbanded);
        for (UUID id : formerAllies) {
            ClanData ally = manager.clan(id);
            if (ally == null || !ally.allies().remove(disbanded)) continue;
            manager.history().record(ally.uuid(), HistoryType.ALLY_REMOVE, null, null, null, 1, "");
            events.accept(new ClanAllyChangeEvent(manager.publish(ally), disbanded, false));
        }
    }

    private void dropRequest(UUID to, UUID from) {
        Map<UUID, Long> in = requests.get(to);
        if (in == null) return;
        in.remove(from);
        if (in.isEmpty()) requests.remove(to);
    }

    /** Drops expired requests (every second). */
    public void expire() {
        long now = clock.getAsLong();
        for (Iterator<Map.Entry<UUID, LinkedHashMap<UUID, Long>>> it = requests.entrySet().iterator(); it.hasNext(); ) {
            Map<UUID, Long> in = it.next().getValue();
            in.values().removeIf(expiry -> expiry <= now);
            if (in.isEmpty()) it.remove();
        }
    }
}
