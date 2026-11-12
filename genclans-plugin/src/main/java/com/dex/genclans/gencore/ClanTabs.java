package com.dex.genclans.gencore;

import com.dex.gencore.api.GenMenuApi;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.menu.MenuTab;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import com.dex.genclans.GenClansPlugin;
import com.dex.genclans.api.ClanRole;
import com.dex.genclans.clan.ClanData;
import com.dex.genclans.clan.InviteManager;
import com.dex.genclans.clan.Managers;
import com.dex.genclans.clan.RolePermission;
import com.dex.genclans.history.HistoryFormat;
import com.dex.genclans.history.HistoryType;
import com.dex.genclans.storage.Database;
import com.dex.genclans.util.Names;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * The Team group of GenCore's main menu (Pika "Team Menu"): Team Members (overview, member heads with stats, raid
 * shield, cube cores, vault), Team Shop (member slots, vault rows, icon, banner), Team Upgrades &amp; Management
 * (settings, alliances), Team Logs (history with a filter). GenEvents adds Team Top and Team Payouts. Only loaded
 * when GenCore is installed.
 */
public final class ClanTabs {

    public static final String GROUP = "team";
    private static final List<String> IDS = List.of("team-members", "team-shop", "team-manage", "team-logs");
    private static final String VAULT_ROWS = "vault-rows-bought";

    private final GenClansPlugin plugin;
    private Cfg cfg;
    /** viewer -> member being managed (Team Members tab). */
    private final Map<UUID, UUID> managing = new HashMap<>();
    /** viewer -> log filter index (-1 = all). */
    private final Map<UUID, Integer> logFilter = new HashMap<>();
    /** viewer -> loaded log page. */
    private final Map<UUID, Database.HistoryPage> logs = new HashMap<>();
    private final Map<UUID, String> logKey = new HashMap<>();

    private ClanTabs(GenClansPlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        cfg = Cfg.load(plugin, "gencore-tabs.yml");
    }

    /** Registers the tabs; returns the instance (to reload / unregister), {@code null} on failure. */
    public static ClanTabs register(GenClansPlugin plugin) {
        ClanTabs t = new ClanTabs(plugin);
        String group = t.cfg.str("group", GROUP);
        GenMenuApi.registerTab(group, t.new Members());
        GenMenuApi.registerTab(group, t.new Shop());
        GenMenuApi.registerTab(group, t.new Manage());
        GenMenuApi.registerTab(group, t.new Logs());
        plugin.clanVault().rowsResolver(t::vaultRows);
        return t;
    }

    public void unregister() {
        for (String id : IDS) GenMenuApi.unregisterTab(id);
        plugin.clanVault().rowsResolver(null);
    }

    // ------------------------------------------------------------------ helpers

    private ClanData clan(Player p) {
        return plugin.manager().of(p.getUniqueId());
    }

    private String name(ClanData c) {
        return c.name().ampersand();
    }

    private String role(ClanRole r) {
        return cfg.str("roles." + r.key(), plugin.roles().display(r));
    }

    private ItemStack icon(String path, Material fallback, Object... ph) {
        return Icons.of(cfg, path, fallback, ph);
    }

    private static void closed(Player p, Runnable r) {
        p.closeInventory();
        r.run();
    }

    private static ItemStack head(UUID player, String name, List<String> lore) {
        ItemStack head = Icons.of(Material.PLAYER_HEAD, name, lore);
        if (head.getItemMeta() instanceof SkullMeta sm) {
            OfflinePlayer op = Bukkit.getOfflinePlayer(player);
            com.dex.gencore.util.Heads.owner(sm, player, op.getName());
            head.setItemMeta(sm);
        }
        return head;
    }

    private static long stat(UUID p, String k) {
        return (long) GenMenuApi.stat(p, k);
    }

    private static String kd(UUID p) {
        double k = GenMenuApi.stat(p, "kills");
        double d = GenMenuApi.stat(p, "deaths");
        return Numbers.format(d <= 0 ? k : Math.round(k / d * 100) / 100.0);
    }

    private ItemStack noClan() {
        return icon("no-clan", Material.BARRIER);
    }

    // ------------------------------------------------------------------ vault rows

    private int maxRows() {
        return Math.max(1, Math.min(6, plugin.genSettings().vaultRows()));
    }

    public int vaultRows(UUID clan) {
        long bought = 0;
        String v = GenMenuApi.profile(clan, VAULT_ROWS);
        try {
            bought = v == null ? 0 : Long.parseLong(v);
        } catch (NumberFormatException ignored) {
            // 0
        }
        return (int) Math.min(maxRows(), cfg.integer("vault.start-rows", 1) + bought);
    }

    /** "Are you sure?" (GenCore confirm prompt) then buy a vault row. */
    private void askRow(Player p, ClanData c, MenuTab.Pane pane) {
        if (!Managers.manages(c, p.getUniqueId())) {
            plugin.messages().send(p, "error-no-permission");
            return;
        }
        if (vaultRows(c.uuid()) >= maxRows()) return;
        pane.confirm("buy", cfg.str("vault.confirm-item", "&#C8A27AVault Row"),
                "&e" + cfg.longValue("vault.row-price-xu", 250) + " Xu", () -> buyRow(p, c, pane::redraw));
    }

    private void buyRow(Player p, ClanData c, Runnable redraw) {
        if (!Managers.manages(c, p.getUniqueId())) {
            plugin.messages().send(p, "error-no-permission");
            return;
        }
        int rows = vaultRows(c.uuid());
        if (rows >= maxRows()) return;
        long price = cfg.longValue("vault.row-price-xu", 250);
        if (!GenMenuApi.takeXu(p, price)) return;
        long bought = rows + 1 - cfg.integer("vault.start-rows", 1);
        GenMenuApi.profile(c.uuid(), VAULT_ROWS, bought);
        plugin.clanVault().resize(c.uuid());
        p.sendMessage(Text.color(Text.fill(cfg.str("vault.bought", "&#7CFC9A✔ Kho clan giờ có %rows% hàng"),
                "rows", rows + 1)));
        redraw.run();
    }

    // ------------------------------------------------------------------ Team Members (overview)

    final class Members implements MenuTab {
        @Override
        public String id() {
            return "team-members";
        }

        @Override
        public ItemStack icon(Player viewer) {
            return ClanTabs.this.icon("tabs.members", Material.PLAYER_HEAD);
        }

        @Override
        public String title(Player viewer) {
            return cfg.str("tabs.members.title", "Team Members");
        }

        @Override
        public void render(Player viewer, int page, Pane pane) {
            ClanData c = clan(viewer);
            if (c == null) {
                renderNoClan(viewer, pane);
                return;
            }
            UUID me = viewer.getUniqueId();
            UUID target = managing.get(me);
            if (target != null && c.isMember(target) && !target.equals(me)) {
                renderManage(viewer, c, target, pane);
                return;
            }
            managing.remove(me);
            int online = 0;
            long kills = 0;
            long deaths = 0;
            for (ClanData.Member m : c.members()) {
                if (Bukkit.getPlayer(m.player()) != null) online++;
                kills += stat(m.player(), "kills");
                deaths += stat(m.player(), "deaths");
            }
            List<String> vices = new ArrayList<>();
            for (UUID v : c.withRole(ClanRole.VICE)) vices.add(Names.of(v));
            pane.content(3, ClanTabs.this.icon("overview", Material.WHITE_BANNER, "clan", name(c),
                    "leader", Names.of(c.leader()), "vices", vices.isEmpty() ? cfg.str("none", "None") : String.join(", ", vices),
                    "kills", Numbers.grouped(kills), "deaths", Numbers.grouped(deaths),
                    "position", plugin.manager().clans() == null ? "-" : "#" + rank(c),
                    "points", Numbers.grouped(c.points()), "online", online, "offline", c.size() - online,
                    "members", c.size(), "slots", c.maxMembers()), null);
            List<ClanData.Member> members = new ArrayList<>(c.members());
            members.sort(Comparator.<ClanData.Member>comparingInt(m -> m.role().ordinal())
                    .thenComparing(m -> Names.of(m.player()).toLowerCase()));
            boolean manager = Managers.manages(c, me);
            int i = 7;
            for (ClanData.Member m : members) {
                if (i >= 28) break;
                UUID u = m.player();
                boolean on = Bukkit.getPlayer(u) != null;
                List<String> lore = new ArrayList<>(Text.fill(cfg.list("member.lore"), "role", role(m.role()),
                        "kd", kd(u), "kills", stat(u, "kills"), "deaths", stat(u, "deaths"),
                        "points", Numbers.grouped(m.contribution()),
                        "streak", GenMenuApi.profile(u, "ks.current") == null ? "0" : GenMenuApi.profile(u, "ks.current"),
                        "highest", stat(u, "highest-killstreak"),
                        "status", cfg.str(on ? "member.online" : "member.offline", "")));
                if (manager && !u.equals(me)) lore.addAll(cfg.list("member.lore-manage"));
                pane.content(i++, head(u, Text.fill(cfg.str("member.name", "&e%player%"), "player", Names.of(u)), lore),
                        click -> {
                            if (!manager || u.equals(me) || !click.isShiftClick()) return;
                            managing.put(me, u);
                            pane.redraw();
                        });
            }
            pane.content(29, ClanTabs.this.icon("shield", Material.SHIELD), click ->
                    closed(viewer, () -> GenMenuApi.openShield(viewer)));
            pane.content(31, ClanTabs.this.icon("cores", Material.SEA_LANTERN), click ->
                    pane.openTab(cfg.str("cores.tab", "shop:utility+turrets")));
            int rows = vaultRows(c.uuid());
            pane.content(33, ClanTabs.this.icon("vault", Material.BARREL, "rows", rows, "max", maxRows(),
                    "price", cfg.longValue("vault.row-price-xu", 250)), click -> {
                if (click == ClickType.RIGHT) askRow(viewer, c, pane);
                else if (click == ClickType.LEFT) closed(viewer, () -> plugin.clanVault().open(viewer));
            });
            if (plugin.manager().can(c, me, RolePermission.INVITE_MEMBERS)) {
                int pending = plugin.manager().invites().ofClan(c.uuid()).size();
                pane.footer(1, ClanTabs.this.icon("invite", Material.LIME_DYE, "pending", pending), click ->
                        closed(viewer, () -> plugin.actions().startInvite(viewer)));
            }
        }

        private int rank(ClanData c) {
            List<ClanData> all = new ArrayList<>(plugin.manager().clans());
            all.sort((a, b) -> Long.compare(b.points(), a.points()));
            return all.indexOf(c) + 1;
        }

        private void renderManage(Player viewer, ClanData c, UUID target, Pane pane) {
            UUID me = viewer.getUniqueId();
            boolean leader = c.leader().equals(me);
            boolean canKick = plugin.manager().can(c, me, RolePermission.KICK_MEMBERS);
            ClanData.Member m = c.member(target);
            pane.content(3, head(target, Text.fill(cfg.str("manage.name", "&eManage %player%"), "player", Names.of(target)),
                    Text.fill(cfg.list("manage.lore"), "role", role(m.role()), "kd", kd(target),
                            "points", Numbers.grouped(m.contribution()))), null);
            if (leader) {
                pane.content(15, ClanTabs.this.icon("manage.promote", Material.LIME_DYE), click -> {
                    plugin.actions().setRole(viewer, target, ClanRole.VICE);
                    pane.redraw();
                });
                pane.content(16, ClanTabs.this.icon("manage.demote", Material.ORANGE_DYE), click -> {
                    plugin.actions().setRole(viewer, target, ClanRole.MEMBER);
                    pane.redraw();
                });
                pane.content(17, ClanTabs.this.icon("manage.transfer", Material.GOLDEN_HELMET), click -> {
                    if (click != ClickType.SHIFT_LEFT) return;
                    managing.remove(me);
                    closed(viewer, () -> plugin.actions().setRole(viewer, target, ClanRole.LEADER));
                });
            }
            if (leader || (canKick && m.role() == ClanRole.MEMBER)) {
                pane.content(19, ClanTabs.this.icon("manage.kick", Material.BARRIER), click -> {
                    if (click != ClickType.SHIFT_RIGHT) return;
                    managing.remove(me);
                    closed(viewer, () -> plugin.actions().kick(viewer, target, true));
                });
            }
            pane.footer(1, ClanTabs.this.icon("manage.back", Material.ARROW), click -> {
                managing.remove(me);
                pane.redraw();
            });
        }

        private void renderNoClan(Player viewer, Pane pane) {
            pane.content(3, ClanTabs.this.icon("create", Material.WHITE_BANNER), click ->
                    closed(viewer, () -> plugin.actions().startCreate(viewer, null)));
            List<InviteManager.Invite> invites = plugin.manager().invites().forPlayer(viewer.getUniqueId());
            int i = 14;
            for (InviteManager.Invite inv : invites) {
                if (i >= 35) break;
                ClanData from = plugin.manager().clan(inv.clan());
                if (from == null) continue;
                pane.content(i++, ClanTabs.this.icon("invite-from", Material.PAPER, "clan", name(from),
                        "inviter", Names.of(inv.inviter())), click -> {
                    if (click == ClickType.LEFT) plugin.actions().accept(viewer, from);
                    else if (click == ClickType.RIGHT) plugin.actions().deny(viewer, from);
                    else return;
                    pane.redraw();
                });
            }
            pane.content(5, ClanTabs.this.icon("list", Material.SPYGLASS), click ->
                    closed(viewer, () -> plugin.guis().openList(viewer)));
        }
    }

    // ------------------------------------------------------------------ Team Shop

    final class Shop implements MenuTab {
        @Override
        public String id() {
            return "team-shop";
        }

        @Override
        public ItemStack icon(Player viewer) {
            return ClanTabs.this.icon("tabs.shop", Material.EMERALD);
        }

        @Override
        public String title(Player viewer) {
            return cfg.str("tabs.shop.title", "Team Shop");
        }

        @Override
        public void render(Player viewer, int page, Pane pane) {
            pane.footer(0, ClanTabs.this.icon("commands", Material.BOOK), null);
            ClanData c = clan(viewer);
            if (c == null) {
                pane.content(17, noClan(), null);
                return;
            }
            UUID me = viewer.getUniqueId();
            int slots = c.maxMembers();
            double price = plugin.genSettings().nextSlotPrice(slots);
            pane.content(9, ClanTabs.this.icon(price < 0 ? "slots.max" : "slots.buy", Material.EXPERIENCE_BOTTLE,
                    "slots", slots, "next", slots + 1, "max", plugin.genSettings().maxSlots(slots),
                    "price", price < 0 ? "-" : Numbers.money(price)), click -> {
                if (click == ClickType.LEFT && price >= 0) {
                    pane.confirm("buy", cfg.str("slots.confirm-item", "&#55FF55Member Slot"), Numbers.money(price),
                            () -> closed(viewer, () -> plugin.genActions().upgradeSlots(viewer)));
                }
            });
            int rows = vaultRows(c.uuid());
            pane.content(11, ClanTabs.this.icon(rows >= maxRows() ? "vault-rows.max" : "vault-rows.buy", Material.BARREL,
                    "rows", rows, "max", maxRows(), "price", cfg.longValue("vault.row-price-xu", 250)), click -> {
                if (click == ClickType.LEFT) askRow(viewer, c, pane);
            });
            pane.content(13, ClanTabs.this.icon("icon", Material.SHIELD), click ->
                    closed(viewer, () -> plugin.guis().openIcons(viewer)));
            pane.content(15, ClanTabs.this.icon("banner", Material.LOOM), click -> {
                if (!plugin.manager().can(c, me, RolePermission.EDIT_FLAG)) {
                    plugin.messages().send(viewer, "error-no-permission");
                    return;
                }
                closed(viewer, () -> plugin.guis().openFlag(viewer));
            });
        }
    }

    // ------------------------------------------------------------------ Team Upgrades & Management

    final class Manage implements MenuTab {
        @Override
        public String id() {
            return "team-manage";
        }

        @Override
        public ItemStack icon(Player viewer) {
            ClanData c = clan(viewer);
            return ClanTabs.this.icon("tabs.manage", Material.WRITABLE_BOOK, "requests",
                    c == null ? 0 : plugin.allies().incoming(c.uuid()).size());
        }

        @Override
        public String title(Player viewer) {
            return cfg.str("tabs.manage.title", "Team Upgrades & Management");
        }

        @Override
        public void render(Player viewer, int page, Pane pane) {
            ClanData c = clan(viewer);
            if (c == null) {
                pane.content(17, noClan(), null);
                return;
            }
            UUID me = viewer.getUniqueId();
            boolean manages = Managers.manages(c, me);
            String pvp = cfg.str(c.friendlyFire() ? "settings.on" : "settings.off", c.friendlyFire() ? "ON" : "OFF");
            pane.content(0, ClanTabs.this.icon("settings.info", Material.WHITE_BANNER, "clan", name(c), "key", c.key(),
                    "description", c.description().isEmpty() ? cfg.str("settings.no-description", "-") : c.description(),
                    "pvp", pvp, "allies", c.allies().size(), "max", plugin.genSettings().allyMax()), null);
            pane.content(1, ClanTabs.this.icon("settings.rename", Material.NAME_TAG), click ->
                    closed(viewer, () -> plugin.actions().startRename(viewer)));
            pane.content(2, ClanTabs.this.icon("settings.description", Material.WRITABLE_BOOK), click ->
                    closed(viewer, () -> plugin.actions().startDescription(viewer)));
            pane.content(3, ClanTabs.this.icon("settings.pvp", Material.IRON_SWORD, "pvp", pvp), click -> {
                plugin.actions().toggleFriendlyFire(viewer);
                pane.redraw();
            });
            pane.content(4, ClanTabs.this.icon("settings.chat", Material.PAPER), null);
            if (c.leader().equals(me)) {
                pane.content(6, ClanTabs.this.icon("settings.disband", Material.TNT), click -> {
                    if (click == ClickType.SHIFT_LEFT) closed(viewer, () -> plugin.actions().disband(viewer));
                });
            } else {
                pane.content(6, ClanTabs.this.icon("settings.leave", Material.OAK_DOOR), click -> {
                    if (click == ClickType.SHIFT_LEFT) closed(viewer, () -> plugin.actions().leave(viewer));
                });
            }
            // alliances: row 2 = allies, row 3-4 = requests
            int i = 14;
            for (UUID id : List.copyOf(c.allies())) {
                ClanData a = plugin.manager().clan(id);
                if (a == null || i >= 21) continue;
                List<String> lore = new ArrayList<>(Text.fill(cfg.list("allies.lore"), "leader", Names.of(a.leader()),
                        "members", a.size(), "slots", a.maxMembers()));
                if (manages) lore.addAll(cfg.list("allies.lore-manage"));
                pane.content(i++, Icons.of(Material.WHITE_BANNER, name(a), lore), click -> {
                    if (click == ClickType.SHIFT_RIGHT && manages) closed(viewer, () -> plugin.genActions().remove(viewer, a.key()));
                });
            }
            i = 21;
            for (UUID id : plugin.allies().incoming(c.uuid())) {
                ClanData from = plugin.manager().clan(id);
                if (from == null || i >= 35) continue;
                List<String> lore = new ArrayList<>(Text.fill(cfg.list("allies.request-lore"),
                        "leader", Names.of(from.leader()), "members", from.size()));
                if (manages) lore.addAll(cfg.list("allies.request-manage"));
                pane.content(i++, Icons.of(Material.PAPER, name(from), lore), click -> {
                    if (!manages) return;
                    if (click == ClickType.LEFT) plugin.genActions().accept(viewer, from.key());
                    else if (click == ClickType.RIGHT) plugin.genActions().deny(viewer, from.key());
                    else return;
                    pane.redraw();
                });
            }
            pane.footer(1, ClanTabs.this.icon("allies.invite", Material.TOTEM_OF_UNDYING, "max",
                    plugin.genSettings().allyMax()), click -> closed(viewer, () ->
                    plugin.messages().send(viewer, "ally-how-to", "max", plugin.genSettings().allyMax())));
            pane.footer(2, ClanTabs.this.icon("settings.list", Material.SPYGLASS), click ->
                    closed(viewer, () -> plugin.guis().openList(viewer)));
        }
    }

    // ------------------------------------------------------------------ Team Logs

    final class Logs implements MenuTab {
        private static final int PER_PAGE = 28;

        @Override
        public String id() {
            return "team-logs";
        }

        @Override
        public ItemStack icon(Player viewer) {
            return ClanTabs.this.icon("tabs.logs", Material.REDSTONE);
        }

        @Override
        public String title(Player viewer) {
            return cfg.str("tabs.logs.title", "Team Logs");
        }

        private List<String> filters() {
            return cfg.keys("logs.filters");
        }

        @Override
        public int pages(Player viewer) {
            Database.HistoryPage p = logs.get(viewer.getUniqueId());
            return p == null ? 1 : Math.max(1, (p.total() + PER_PAGE - 1) / PER_PAGE);
        }

        @Override
        public void render(Player viewer, int page, Pane pane) {
            ClanData c = clan(viewer);
            if (c == null) {
                pane.content(17, noClan(), null);
                return;
            }
            UUID me = viewer.getUniqueId();
            int f = logFilter.getOrDefault(me, -1);
            List<String> filters = filters();
            String key = c.uuid() + ":" + f + ":" + page;
            Database.HistoryPage loaded = logs.get(me);
            if (loaded == null || !key.equals(logKey.get(me))) {
                pane.content(17, ClanTabs.this.icon("logs.loading", Material.CLOCK), null);
                load(viewer, c.uuid(), f, page, key, pane);
            } else {
                HistoryFormat format = new HistoryFormat(plugin.menus().menu("clan-history"), plugin.messages(),
                        plugin.roles(), plugin.icons(), plugin.pointsConfig().zone());
                int i = 0;
                for (Database.HistoryRow row : loaded.rows()) {
                    if (i >= PER_PAGE) break;
                    HistoryFormat.Sheet s = format.render(row);
                    pane.content(i++, sheet(s), null);
                }
                if (loaded.rows().isEmpty()) pane.content(17, ClanTabs.this.icon("logs.empty", Material.BARRIER), null);
            }
            List<String> lore = new ArrayList<>(cfg.list("logs.filter.lore-top"));
            lore.add(Text.fill(cfg.str(f < 0 ? "logs.filter.line-selected" : "logs.filter.line", "%name%"),
                    "name", cfg.str("logs.filter.all", "All Logs")));
            for (int k = 0; k < filters.size(); k++) {
                lore.add(Text.fill(cfg.str(f == k ? "logs.filter.line-selected" : "logs.filter.line", "%name%"),
                        "name", cfg.str("logs.filters." + filters.get(k) + ".name", filters.get(k))));
            }
            lore.addAll(cfg.list("logs.filter.lore-bottom"));
            pane.footer(1, Icons.of(Material.HOPPER, cfg.str("logs.filter.name", "&#FF5555Logs Filter"), lore), click -> {
                int next = f + 1 >= filters.size() ? -1 : f + 1;
                logFilter.put(me, next);
                logs.remove(me);
                pane.redraw();
            });
        }

        private ItemStack sheet(HistoryFormat.Sheet s) {
            ItemStack item = new ItemStack(Material.PAPER);
            ItemMeta meta = item.getItemMeta();
            meta.displayName(com.dex.genclans.text.Text.parse(s.name()).decorationIfAbsent(TextDecoration.ITALIC,
                    TextDecoration.State.FALSE));
            List<Component> lore = new ArrayList<>();
            for (String l : s.lore()) {
                lore.add(com.dex.genclans.text.Text.parse(l).decorationIfAbsent(TextDecoration.ITALIC,
                        TextDecoration.State.FALSE));
            }
            meta.lore(lore);
            item.setItemMeta(meta);
            return item;
        }

        private void load(Player viewer, UUID clan, int f, int page, String key, Pane pane) {
            List<String> types = new ArrayList<>();
            List<String> filters = filters();
            if (f >= 0 && f < filters.size()) {
                for (String t : cfg.list("logs.filters." + filters.get(f) + ".types")) {
                    HistoryType ht = HistoryType.of(t);
                    if (ht != null) types.add(ht.key());
                }
            }
            UUID me = viewer.getUniqueId();
            logKey.put(me, key);
            plugin.database().historyPage(clan, types, page * PER_PAGE, PER_PAGE).whenComplete((r, error) ->
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (error != null) plugin.getLogger().log(Level.WARNING, "Could not read the clan history", error);
                        if (!key.equals(logKey.get(me))) return;
                        logs.put(me, r == null ? new Database.HistoryPage(List.of(), 0) : r);
                        pane.redraw();
                    }));
        }
    }
}
