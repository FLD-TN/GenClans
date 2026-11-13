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

    public ClanVault(GenClansPlugin plugin) {
        this.plugin = plugin;
        plugin.database().write("clan vault table", c -> {
            try (var st = c.createStatement()) {
                st.execute("CREATE TABLE IF NOT EXISTS clan_vault (clan TEXT PRIMARY KEY, data BLOB NOT NULL)");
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
        ClanData clan = plugin.manager().of(p.getUniqueId());
        if (clan == null) {
            plugin.messages().send(p, "error-not-in-clan");
            return;
        }
        if (!plugin.manager().can(clan, p.getUniqueId(), com.dex.genclans.clan.RolePermission.USE_VAULT)) {
            plugin.messages().send(p, "error-no-permission");
            return;
        }
        Holder h = open.get(clan.uuid());
        if (h == null) {
            h = new Holder(clan.uuid());
            h.inventory = Bukkit.createInventory(h, rows(clan.uuid()) * 9,
                    Text.parse(Text.legacyToMini(plugin.genSettings().vaultTitle()).replace("%clan%", clan.name().mini())));
            ItemStack[] items = load(clan.uuid());
            if (items != null) {
                for (int i = 0; i < items.length && i < h.inventory.getSize(); i++) h.inventory.setItem(i, items[i]);
            }
            open.put(clan.uuid(), h);
        }
        p.openInventory(h.inventory);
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
        if (h.inventory.getViewers().size() <= 1) open.remove(h.clan());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDisband(ClanDisbandEvent event) {
        UUID clan = event.clan().uuid();
        Holder h = open.remove(clan);
        if (h != null) {
            for (var viewer : java.util.List.copyOf(h.inventory.getViewers())) viewer.closeInventory();
            // the items go to whoever disbanded (or are lost for staff disbands)
            Player actor = event.actor() == null ? null : Bukkit.getPlayer(event.actor());
            if (actor != null) {
                for (ItemStack it : h.inventory.getContents()) {
                    if (it == null) continue;
                    actor.getInventory().addItem(it).values()
                            .forEach(left -> actor.getWorld().dropItemNaturally(actor.getLocation(), left));
                }
            }
        }
        plugin.database().write("delete clan vault " + clan, c -> {
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM clan_vault WHERE clan = ?")) {
                ps.setString(1, clan.toString());
                ps.executeUpdate();
            }
            return null;
        });
    }
}
