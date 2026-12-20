package com.dex.genclans.api;

import com.dex.genclans.clan.ClanIndex;
import com.dex.genclans.clan.ClanSnapshot;
import com.dex.genclans.config.RoleRegistry;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/** {@link ClanService} over the thread-safe {@link ClanIndex}: every method is safe from any thread. */
public final class ClanServiceImpl implements ClanService {

    private final ClanIndex index;
    private final Supplier<RoleRegistry> roles;

    public ClanServiceImpl(ClanIndex index, Supplier<RoleRegistry> roles) {
        this.index = index;
        this.roles = roles;
    }

    @Override
    public Optional<Clan> clan(UUID clanUuid) {
        return Optional.ofNullable(index.get(clanUuid));
    }

    @Override
    public Optional<Clan> clanByKey(String key) {
        return Optional.ofNullable(index.byKey(key));
    }

    @Override
    public Optional<Clan> clanOf(UUID player) {
        return Optional.ofNullable(index.of(player));
    }

    @Override
    public Optional<ClanRole> roleOf(UUID player) {
        ClanSnapshot clan = index.of(player);
        return clan == null ? Optional.empty() : Optional.ofNullable(clan.roleOf(player));
    }

    private volatile java.util.function.BiFunction<UUID, org.bukkit.inventory.ItemStack, org.bukkit.inventory.ItemStack> vault;

    /** Set by the plugin: puts items into a clan's vault ({@link #depositVault}). */
    public void vault(java.util.function.BiFunction<UUID, org.bukkit.inventory.ItemStack, org.bukkit.inventory.ItemStack> deposit) {
        this.vault = deposit;
    }

    @Override
    public org.bukkit.inventory.ItemStack depositVault(UUID clanUuid, org.bukkit.inventory.ItemStack item) {
        var v = vault;
        if (v == null || clanUuid == null || item == null) return item;
        return v.apply(clanUuid, item);
    }

    private volatile com.dex.genclans.history.ClanHistory.Recorder history = com.dex.genclans.history.ClanHistory.Recorder.NONE;

    /** Set by the plugin: where reward / points entries of other plugins go. */
    public void history(com.dex.genclans.history.ClanHistory.Recorder history) {
        this.history = history == null ? com.dex.genclans.history.ClanHistory.Recorder.NONE : history;
    }

    @Override
    public org.bukkit.inventory.ItemStack depositVault(UUID clanUuid, org.bukkit.inventory.ItemStack item, String source) {
        int before = item == null ? 0 : item.getAmount();
        org.bukkit.inventory.ItemStack template = item == null ? null : item.clone();
        org.bukkit.inventory.ItemStack rest = depositVault(clanUuid, item);
        int stored = before - (rest == null ? 0 : rest.getAmount());
        if (stored > 0 && template != null) {
            history.record(clanUuid, com.dex.genclans.history.HistoryType.VAULT_REWARD, null, "", null, stored,
                    com.dex.genclans.item.ItemNames.mini(template) + com.dex.genclans.history.HistoryType.SEPARATOR
                            + (source == null ? "" : source));
        }
        return rest;
    }

    @Override
    public void logReward(UUID clanUuid, UUID receiver, org.bukkit.inventory.ItemStack item, String source) {
        if (clanUuid == null || item == null || item.getAmount() <= 0) return;
        history.record(clanUuid, com.dex.genclans.history.HistoryType.REWARD_RECEIVE, receiver, null, null,
                item.getAmount(), com.dex.genclans.item.ItemNames.mini(item) + com.dex.genclans.history.HistoryType.SEPARATOR
                        + (source == null ? "" : source));
    }

    @Override
    public void logPoints(UUID clanUuid, UUID actor, long amount, String reason) {
        if (clanUuid == null || amount == 0) return;
        history.record(clanUuid, amount > 0 ? com.dex.genclans.history.HistoryType.POINTS_ADD
                        : com.dex.genclans.history.HistoryType.POINTS_TAKE, actor, actor == null ? "" : null, null,
                Math.abs(amount), reason == null ? "" : reason);
    }

    private volatile java.util.function.BiPredicate<UUID, String> permissions;

    /** Set by the plugin: the clan permission check (roles.yml + Team Permissions). */
    public void permissions(java.util.function.BiPredicate<UUID, String> check) {
        this.permissions = check;
    }

    @Override
    public boolean hasPermission(UUID player, String permission) {
        java.util.function.BiPredicate<UUID, String> p = permissions;
        if (p != null) return p.test(player, permission);
        return roleOf(player).map(r -> r == ClanRole.LEADER).orElse(false);
    }

    @Override
    public String roleDisplay(ClanRole role) {
        if (role == null) return "";
        RoleRegistry r = roles.get();
        return r == null ? role.key() : r.display(role);
    }

    @Override
    public String roleColor(ClanRole role) {
        if (role == null) return "";
        RoleRegistry r = roles.get();
        return r == null ? "" : r.info(role).colorLegacy();
    }

    @Override
    public Collection<Clan> clans() {
        return List.copyOf(index.all());
    }

    @Override
    public ClanRelation relation(UUID a, UUID b) {
        if (a == null || b == null) return ClanRelation.NONE;
        if (a.equals(b)) return ClanRelation.SELF;
        if (sameClan(a, b)) return ClanRelation.SAME_CLAN;
        return alliedPlayers(a, b) ? ClanRelation.ALLY : ClanRelation.NONE;
    }

    /** Both players are in clans that are allies, and alliances count in gameplay ({@code ally.friendly}). */
    private boolean alliedPlayers(UUID a, UUID b) {
        if (!com.dex.genclans.config.GenSettings.alliesFriendly()) return false;
        ClanSnapshot ca = index.of(a);
        ClanSnapshot cb = index.of(b);
        return ca != null && cb != null && ca.allies().contains(cb.uuid());
    }

    @Override
    public boolean isAlly(UUID clanA, UUID clanB) {
        if (clanA == null || clanB == null || clanA.equals(clanB)) return false;
        // ally.friendly false (owner 20/12/2026): allies fight, raid and play events as outsiders
        if (!com.dex.genclans.config.GenSettings.alliesFriendly()) return false;
        ClanSnapshot a = index.get(clanA);
        return a != null && a.allies().contains(clanB);
    }

    @Override
    public boolean sameClan(UUID a, UUID b) {
        if (a == null || b == null || a.equals(b)) return false;
        ClanSnapshot clan = index.of(a);
        return clan != null && clan.members().contains(b);
    }

    @Override
    public boolean isFriendly(UUID a, UUID b) {
        if (a == null || b == null) return false;
        return a.equals(b) || sameClan(a, b) || alliedPlayers(a, b);
    }

    @Override
    public List<Clan> top(int limit) {
        if (limit <= 0) return List.of();
        List<ClanSnapshot> ranked = index.ranked();
        return new ArrayList<>(ranked.subList(0, Math.min(limit, ranked.size())));
    }

    @Override
    public int rank(UUID clanUuid) {
        return clanUuid == null ? 0 : index.rank(clanUuid);
    }
}
