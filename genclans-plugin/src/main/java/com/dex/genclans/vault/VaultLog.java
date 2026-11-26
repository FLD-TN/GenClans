package com.dex.genclans.vault;

import com.dex.genclans.GenClansPlugin;
import com.dex.genclans.history.HistoryType;
import com.dex.genclans.item.ItemNames;
import org.bukkit.Bukkit;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Nhật ký Kho bang hội (owner 26/11/2026): who took what out of the vault and who put what in, so a member cannot
 * quietly empty it. Every click / drag in a vault is measured on the next tick: the vault's change per item is matched
 * with the clicking player's own change (inventory + cursor), so several members using the vault at once, a reward
 * arriving meanwhile or an item picked up from the ground are never written on the wrong person. What a player moved
 * is added up while the vault is open and written when it closes: one history row per item ("rút x3 Golden Apple").
 * Throwing an item straight out of a vault slot (Q) is blocked: it would leave without passing the player.
 */
public final class VaultLog implements Listener {

    /** Item counts, items told apart by {@link ItemStack#isSimilar}. */
    static final class Counts {
        final List<ItemStack> keys = new ArrayList<>();
        final List<Integer> amounts = new ArrayList<>();

        void add(ItemStack item, int amount) {
            if (item == null || item.getType().isAir() || amount == 0) return;
            for (int i = 0; i < keys.size(); i++) {
                if (keys.get(i).isSimilar(item)) {
                    amounts.set(i, amounts.get(i) + amount);
                    return;
                }
            }
            ItemStack key = item.clone();
            key.setAmount(1);
            keys.add(key);
            amounts.add(amount);
        }

        int get(ItemStack item) {
            for (int i = 0; i < keys.size(); i++) if (keys.get(i).isSimilar(item)) return amounts.get(i);
            return 0;
        }

        static Counts of(ItemStack... items) {
            Counts c = new Counts();
            for (ItemStack it : items) if (it != null) c.add(it, it.getAmount());
            return c;
        }

        /** this - other, per item. */
        Counts minus(Counts other) {
            Counts out = new Counts();
            for (int i = 0; i < keys.size(); i++) out.add(keys.get(i), amounts.get(i));
            for (int i = 0; i < other.keys.size(); i++) out.add(other.keys.get(i), -other.amounts.get(i));
            return out;
        }
    }

    /** What one player moved while the vault was open: + = put in, - = taken out. */
    private record Session(UUID clan, Counts moved) {}

    private final GenClansPlugin plugin;
    /** This tick: each vault's contents before the first click, and its inventory. */
    private final Map<UUID, Counts> vaultBefore = new HashMap<>();
    private final Map<UUID, Inventory> vaultInv = new HashMap<>();
    /** This tick: each clicking player's inventory + cursor before his first click, and his vault. */
    private final Map<UUID, Counts> playerBefore = new LinkedHashMap<>();
    private final Map<UUID, UUID> playerVault = new HashMap<>();
    private boolean flushQueued;
    private final Map<UUID, Session> sessions = new HashMap<>();

    public VaultLog(GenClansPlugin plugin) {
        this.plugin = plugin;
    }

    private static ClanVault.Holder vault(Inventory top) {
        return top != null && top.getHolder(false) instanceof ClanVault.Holder h ? h : null;
    }

    private static Counts playerCounts(HumanEntity p) {
        Counts c = Counts.of(p.getInventory().getContents());
        ItemStack cursor = p.getItemOnCursor();
        if (cursor != null) c.add(cursor, cursor.getAmount());
        return c;
    }

    /** Q / Ctrl+Q on a vault slot: the item would leave the vault without passing through the player. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDropFromVault(InventoryClickEvent event) {
        if (vault(event.getView().getTopInventory()) == null) return;
        InventoryAction a = event.getAction();
        if ((a == InventoryAction.DROP_ALL_SLOT || a == InventoryAction.DROP_ONE_SLOT)
                && event.getClickedInventory() == event.getView().getTopInventory()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        before(event.getWhoClicked(), vault(event.getView().getTopInventory()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        before(event.getWhoClicked(), vault(event.getView().getTopInventory()));
    }

    private void before(HumanEntity who, ClanVault.Holder h) {
        if (h == null || !(who instanceof Player p)) return;
        UUID id = p.getUniqueId();
        playerBefore.putIfAbsent(id, playerCounts(p));
        playerVault.put(id, h.clan());
        vaultBefore.computeIfAbsent(h.clan(), c -> Counts.of(h.getInventory().getContents()));
        vaultInv.put(h.clan(), h.getInventory());
        if (!flushQueued) {
            flushQueued = true;
            Bukkit.getScheduler().runTask(plugin, this::flush);
        }
    }

    /** Matches this tick's vault changes with the clicking players' changes. */
    private void flush() {
        flushQueued = false;
        if (playerBefore.isEmpty()) return;
        Map<UUID, Counts> vaultDelta = new HashMap<>();
        for (var e : vaultBefore.entrySet()) {
            Inventory inv = vaultInv.get(e.getKey());
            if (inv != null) vaultDelta.put(e.getKey(), Counts.of(inv.getContents()).minus(e.getValue()));
        }
        for (var e : playerBefore.entrySet()) {
            Player p = Bukkit.getPlayer(e.getKey());
            UUID clan = playerVault.get(e.getKey());
            Counts v = clan == null ? null : vaultDelta.get(clan);
            if (p == null || v == null) continue;
            Counts mine = playerCounts(p).minus(e.getValue());
            Session s = sessions.computeIfAbsent(e.getKey(), k -> new Session(clan, new Counts()));
            for (int i = 0; i < mine.keys.size(); i++) {
                ItemStack key = mine.keys.get(i);
                int pd = mine.amounts.get(i);
                int vd = v.get(key);
                int moved = 0;
                if (pd > 0 && vd < 0) moved = -Math.min(pd, -vd);       // taken out
                else if (pd < 0 && vd > 0) moved = Math.min(-pd, vd);   // put in
                if (moved == 0) continue;
                s.moved().add(key, moved);
                v.add(key, -moved);                                     // what is left for other players this tick
            }
        }
        vaultBefore.clear();
        vaultInv.clear();
        playerBefore.clear();
        playerVault.clear();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent event) {
        if (vault(event.getInventory()) == null) return;
        flush();
        write(event.getPlayer().getUniqueId());
    }

    /** Plugin disabled: rows of players still in a vault. */
    public void shutdown() {
        flush();
        for (UUID p : List.copyOf(sessions.keySet())) write(p);
    }

    /** One history row per item the player moved (net) while the vault was open. */
    private void write(UUID player) {
        Session s = sessions.remove(player);
        if (s == null) return;
        for (int i = 0; i < s.moved().keys.size(); i++) {
            int n = s.moved().amounts.get(i);
            if (n == 0) continue;
            plugin.manager().history().record(s.clan(), n > 0 ? HistoryType.VAULT_DEPOSIT : HistoryType.VAULT_WITHDRAW,
                    player, null, null, Math.abs(n), ItemNames.mini(s.moved().keys.get(i)));
        }
    }
}
