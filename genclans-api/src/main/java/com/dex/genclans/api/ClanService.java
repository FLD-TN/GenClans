package com.dex.genclans.api;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Read access to clans, registered in Bukkit's {@code ServicesManager} (§3).
 *
 * <p><b>Threads:</b> every method is safe from any thread (CrazyEnchantments calls {@link #isFriendly} off the
 * main thread) and never throws.
 */
public interface ClanService {

    Optional<Clan> clan(UUID clanUuid);

    /** By command key ({@link Clan#key()}), case-insensitive. */
    Optional<Clan> clanByKey(String key);

    /** The clan of a player. */
    Optional<Clan> clanOf(UUID player);

    Optional<ClanRole> roleOf(UUID player);

    /**
     * Whether the player's clan role (with the clan's own Team Permissions changes) holds a permission of roles.yml,
     * e.g. {@code PLACE_CORE}. The leader holds every one; false without a clan or for an unknown name.
     */
    default boolean hasPermission(UUID player, String permission) {
        return roleOf(player).map(r -> r == ClanRole.LEADER).orElse(false);
    }

    /** Display name of a role from {@code roles.yml}, e.g. {@code Minh Chủ}. */
    String roleDisplay(ClanRole role);

    /** Legacy colour of a role from {@code roles.yml}, e.g. {@code §c}. */
    String roleColor(ClanRole role);

    /** Every clan. */
    Collection<Clan> clans();

    ClanRelation relation(UUID a, UUID b);

    /** True when both players are members of the same clan ({@code a != b}). */
    boolean sameClan(UUID a, UUID b);

    /**
     * True when {@code b} is an ally of {@code a} for CrazyEnchantments: same player, same clan or allied clans.
     * Clan members are allies even when the clan has friendly fire on (§10.1). Allied clans only count while
     * {@code ally.friendly} is true.
     */
    boolean isFriendly(UUID a, UUID b);

    /**
     * True when the two clans are allies (liên minh) that count as friends in gameplay. False for the same clan, a null
     * id, or while {@code ally.friendly} is false (GenPvP 20/12/2026: allies still fight, raid and play events apart;
     * the alliance itself is {@link Clan#allies()}).
     */
    boolean isAlly(UUID clanA, UUID clanB);

    /** Clans ordered by points (highest first), at most {@code limit}. */
    List<Clan> top(int limit);

    /** 1-based rank of a clan by points, 0 if the clan does not exist. */
    int rank(UUID clanUuid);

    /**
     * Puts an item into the clan's Kho bang hội (GenEvents outpost rewards). <b>Main thread only.</b> Returns what
     * did not fit: {@code null} when all of it was stored, the item itself when the vault cannot take it right now
     * (unknown clan, vault being read, older GenClans).
     */
    default org.bukkit.inventory.ItemStack depositVault(UUID clanUuid, org.bukkit.inventory.ItemStack item) {
        return item;
    }

    /**
     * {@link #depositVault(UUID, org.bukkit.inventory.ItemStack)} that also writes what was stored in the clan's history
     * (Lịch sử > Kho). {@code source}: where it came from, legacy colours ("Cứ Điểm &amp;lLIFESPRING"). Main thread only.
     */
    default org.bukkit.inventory.ItemStack depositVault(UUID clanUuid, org.bukkit.inventory.ItemStack item, String source) {
        return depositVault(clanUuid, item);
    }

    /** History: {@code receiver} (a member) got {@code item} as a reward from {@code source}. Main thread only. */
    default void logReward(UUID clanUuid, UUID receiver, org.bukkit.inventory.ItemStack item, String source) {
    }

    /**
     * History: clan points added (negative = removed). {@code actor} = the player who earned them ({@code null} = the
     * clan / staff), {@code reason} in legacy colours ("Giữ Cứ Điểm &amp;lIRONWALL"). Main thread only.
     */
    default void logPoints(UUID clanUuid, UUID actor, long amount, String reason) {
    }
}
