package com.dex.genclans.vault;

import com.dex.genclans.GenClansPlugin;
import com.dex.genclans.api.event.ClanDisbandEvent;
import com.dex.genclans.clan.ClanData;
import com.dex.genclans.text.Text;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Kho chung (GenClans 0.1.0): one shared chest per clan that every member can open with {@code /clan kho}. Members
 * see the same inventory live; it is saved when closed, every minute and at shutdown.
 */
public final class ClanVault implements Listener {

    /** Marks the inventory as a clan vault. */
    public static final class Holder implements InventoryHolder {
        private final UUID clan;
        private Inventory inventory;

        Holder(UUID clan) {
            this.clan = clan;
        }

        public UUID clan() {
            return clan;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final GenClansPlugin plugin;
    private final Map<UUID, Holder> open = new HashMap<>();
    /** Clans whose vault is being read from the database right now. */
    private final java.util.Set<UUID> loading = new java.util.HashSet<>();

    public ClanVault(GenClansPlugin plugin) {
        this.plugin = plugin;
        plugin.database().write("clan vault table", c -> {
            try (var st = c.createStatement()) {
                st.execute("CREATE TABLE IF NOT EXISTS clan_vault (clan TEXT PRIMARY KEY, data BLOB NOT NULL)");
                // vaults of disbanded clans nobody could receive (kept for staff, never deleted)
                st.execute("CREATE TABLE IF NOT EXISTS clan_vault_disbanded (clan TEXT NOT NULL, leader TEXT, "
                        + "at INTEGER NOT NULL, data BLOB NOT NULL)");
            }
            return null;
        });
    }

    /** Rows of a clan's vault; GenCore's team shop sells more ({@link #rowsResolver}). */
    private volatile java.util.function.ToIntFunction<UUID> rowsResolver;

    public void rowsResolver(java.util.function.ToIntFunction<UUID> resolver) {
        this.rowsResolver = resolver;
    }

    public int rows(UUID clan) {
        int r = rowsResolver == null ? plugin.genSettings().vaultRows() : rowsResolver.applyAsInt(clan);
        return Math.max(1, Math.min(6, r));
    }

    /** After buying rows: saves, closes it for the viewers and rebuilds it with the new size next time. */
    public void resize(UUID clan) {
        Holder h = open.remove(clan);
        if (h == null) return;
        save(h);
        for (var viewer : java.util.List.copyOf(h.inventory.getViewers())) viewer.closeInventory();
    }

    /** Opens the clan's vault for a member. */
    public void open(Player p) {
        if (!com.dex.genclans.config.GenSettings.vaultOpen()) {
            plugin.messages().send(p, "vault-disabled");
            return;
        }
        ClanData clan = plugin.manager().of(p.getUniqueId());
        if (clan == null) {
            plugin.messages().send(p, "error-not-in-clan");
            return;
        }
        if (!plugin.manager().can(clan, p.getUniqueId(), com.dex.genclans.clan.RolePermission.USE_VAULT)) {
            plugin.messages().send(p, "error-no-permission");
            return;
        }
        if (inCombat(p)) return;
        UUID id = clan.uuid();
        Holder h = open.get(id);
        if (h != null) {
            p.openInventory(h.inventory);
            return;
        }
        if (!loading.add(id)) return;
        // read on the database thread (after the writes queued before): the main thread never waits
        plugin.database().submit(c -> query(c, id)).whenComplete((data, error) -> Bukkit.getScheduler().runTask(plugin, () -> {
            loading.remove(id);
            if (error != null) {
                plugin.getLogger().severe("Could not read the vault of " + id + ": " + error.getMessage());
                return;
            }
            ClanData now = plugin.manager().of(p.getUniqueId());
            if (!p.isOnline() || now == null || !now.uuid().equals(id)) return;
            Holder again = open.get(id);
            if (again == null) {
                again = new Holder(id);
                again.inventory = Bukkit.createInventory(again, rows(id) * 9,
                        Text.parse(Text.legacyToMini(plugin.genSettings().vaultTitle()).replace("%clan%", now.name().mini())));
                ItemStack[] items = decode(id, data);
                if (items != null) {
                    for (int i = 0; i < items.length && i < again.inventory.getSize(); i++) again.inventory.setItem(i, items[i]);
                }
                open.put(id, again);
            }
            p.openInventory(again.inventory);
        }));
    }

    /**
     * Puts an item into a clan's vault (GenEvents outpost rewards, main thread). The vault is read now when nobody has
     * it open and stays loaded like an opened one (saved at once, dropped by {@link #saveAll} when nobody looks).
     * Returns what did not fit; the whole item when the vault is being read for a member right now (try later).
     */
    public ItemStack deposit(UUID clan, ItemStack item) {
        if (item == null || item.getType().isAir()) return null;
        // vault closed: nothing goes in (GenEvents keeps the rest owed and gives it to the leader later)
        if (!com.dex.genclans.config.GenSettings.vaultOpen()) return item;
        ClanData data = plugin.manager().clan(clan);
        if (data == null || loading.contains(clan)) return item;
        Holder h = open.get(clan);
        if (h == null) {
            byte[] raw;
            try {
                raw = plugin.database().call(c -> query(c, clan));
            } catch (Exception ex) {
                plugin.getLogger().severe("Could not read the vault of " + clan + ": " + ex.getMessage());
                return item;
            }
            ItemStack[] items = null;
            if (raw != null) {
                // unreadable data: never overwrite it with a new vault
                items = decode(clan, raw);
                if (items == null) return item;
            }
            h = new Holder(clan);
            h.inventory = Bukkit.createInventory(h, rows(clan) * 9,
                    Text.parse(Text.legacyToMini(plugin.genSettings().vaultTitle()).replace("%clan%", data.name().mini())));
            if (items != null) {
                for (int i = 0; i < items.length && i < h.inventory.getSize(); i++) h.inventory.setItem(i, items[i]);
            }
            open.put(clan, h);
        }
        var left = h.inventory.addItem(item.clone()).values();
        save(h);
        return left.isEmpty() ? null : left.iterator().next();
    }

    /** GenCore's combat tag (no vault while fighting), when GenCore is installed. */
    private boolean inCombat(Player p) {
        if (!Bukkit.getPluginManager().isPluginEnabled("GenCore")) return false;
        try {
            return com.dex.gencore.api.GenMenuApi.denyInCombat(p);
        } catch (Throwable t) {
            return false;
        }
    }

    private static byte[] query(java.sql.Connection c, UUID clan) throws java.sql.SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT data FROM clan_vault WHERE clan = ?")) {
            ps.setString(1, clan.toString());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getBytes(1) : null;
            }
        }
    }

    private ItemStack[] decode(UUID clan, byte[] data) {
        try {
            return data == null ? null : ItemStack.deserializeItemsFromBytes(data);
        } catch (Exception ex) {
            plugin.getLogger().severe("Could not read the vault of " + clan + ": " + ex.getMessage());
            return null;
        }
    }

    private ItemStack[] load(UUID clan) {
        try {
            byte[] data = plugin.database().call(c -> {
                try (PreparedStatement ps = c.prepareStatement("SELECT data FROM clan_vault WHERE clan = ?")) {
                    ps.setString(1, clan.toString());
                    try (ResultSet rs = ps.executeQuery()) {
                        return rs.next() ? rs.getBytes(1) : null;
                    }
                }
            });
            return data == null ? null : ItemStack.deserializeItemsFromBytes(data);
        } catch (Exception ex) {
            plugin.getLogger().severe("Could not read the vault of " + clan + ": " + ex.getMessage());
            return null;
        }
    }

    private void save(Holder h) {
        byte[] data = ItemStack.serializeItemsAsBytes(h.inventory.getContents());
        UUID clan = h.clan();
        plugin.database().write("clan vault " + clan, c -> {
            try (PreparedStatement ps = c.prepareStatement("INSERT OR REPLACE INTO clan_vault VALUES (?, ?)")) {
                ps.setString(1, clan.toString());
                ps.setBytes(2, data);
                ps.executeUpdate();
            }
            return null;
        });
    }

    /** Every minute and at shutdown; vaults nobody looks at are dropped from memory. */
    public void saveAll() {
        for (var it = open.values().iterator(); it.hasNext(); ) {
            Holder h = it.next();
            save(h);
            if (h.inventory.getViewers().isEmpty()) it.remove();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder(false) instanceof Holder h)) return;
        save(h);
        // the player's own file at once too: after a crash the items are never both in the vault and the inventory
        if (event.getPlayer() instanceof Player p && p.isOnline()) p.saveData();
        if (h.inventory.getViewers().size() <= 1) open.remove(h.clan());
    }

    /** Left or kicked (or lost the vault permission later): the vault closes for them at once. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onLeave(com.dex.genclans.api.event.ClanMemberLeaveEvent event) {
        Holder h = open.get(event.clan().uuid());
        if (h == null) return;
        for (var viewer : java.util.List.copyOf(h.inventory.getViewers())) {
            if (viewer.getUniqueId().equals(event.player())) viewer.closeInventory();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDisband(ClanDisbandEvent event) {
        UUID clan = event.clan().uuid();
        UUID leader = event.clan().leader();
        Player actor = event.actor() == null ? null : Bukkit.getPlayer(event.actor());
        Holder h = open.remove(clan);
        ItemStack[] items = null;
        if (h != null) {
            for (var viewer : java.util.List.copyOf(h.inventory.getViewers())) viewer.closeInventory();
            items = h.inventory.getContents();
        } else if (actor != null) {
            // the vault was closed: its items are in the database (read now, the disband is rare)
            try {
                items = decode(clan, plugin.database().call(c -> query(c, clan)));
            } catch (java.sql.SQLException ex) {
                plugin.getLogger().severe("Could not read the vault of disbanded clan " + clan + ": " + ex.getMessage());
            }
        }
        if (actor != null && items != null) {
            // the items go to whoever disbanded
            for (ItemStack it : items) {
                if (it == null) continue;
                actor.getInventory().addItem(it).values()
                        .forEach(left -> actor.getWorld().dropItemNaturally(actor.getLocation(), left));
            }
            actor.saveData();
            delete(clan);
            return;
        }
        // nobody online to receive them (staff disband, inactive clan): kept in clan_vault_disbanded, never lost
        byte[] data = h == null ? null : ItemStack.serializeItemsAsBytes(h.inventory.getContents());
        plugin.database().write("keep vault of disbanded clan " + clan, c -> {
            try (PreparedStatement ps = c.prepareStatement(data != null
                    ? "INSERT INTO clan_vault_disbanded VALUES (?, ?, ?, ?)"
                    : "INSERT INTO clan_vault_disbanded SELECT clan, ?, ?, data FROM clan_vault WHERE clan = ?")) {
                if (data != null) {
                    ps.setString(1, clan.toString());
                    ps.setString(2, leader == null ? null : leader.toString());
                    ps.setLong(3, System.currentTimeMillis());
                    ps.setBytes(4, data);
                } else {
                    ps.setString(1, leader == null ? null : leader.toString());
                    ps.setLong(2, System.currentTimeMillis());
                    ps.setString(3, clan.toString());
                }
                ps.executeUpdate();
            }
            return null;
        });
        plugin.getLogger().warning("Vault of disbanded clan " + clan + " kept in clan_vault_disbanded (nobody online to receive it)");
        delete(clan);
    }

    private void delete(UUID clan) {
        plugin.database().write("delete clan vault " + clan, c -> {
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM clan_vault WHERE clan = ?")) {
                ps.setString(1, clan.toString());
                ps.executeUpdate();
            }
            return null;
        });
    }
}
