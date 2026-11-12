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
 * The Team group of GenCore's main menu, Pika layout (team-menu.yml):
 * <ul>
 *   <li>Team Members: overview (leader head, 5), member heads 21-25, vault 39, cube cores 41, respawn beacon 42,
 *   raid shield 43; also shows another team read only ({@code /clan info <team>}, a click in Team Top)</li>
 *   <li>Team Upgrades &amp; Management: sub tabs on row 0 (2 Team Shop, 3 Team Management) lit on row 1;
 *   shop = +1 member slot (32), information (50)</li>
 *   <li>Team Logs, Team Cosmetics (tag colour, bracket colour, bracket symbol, banner)</li>
 * </ul>
 * GenEvents adds Team Top and Team Payouts. Only loaded when GenCore is installed.
 */
public final class ClanTabs {

    public static final String GROUP = "team";
    private static final List<String> IDS = List.of("team-members", "team-shop", "team-manage", "team-logs",
            "team-cosmetics");
    private static final String VAULT_ROWS = "vault-rows-bought";
    private static final int[] MEMBER_SLOTS = {21, 22, 23, 24, 25};
    private static final int[] OPTION_SLOTS = {20, 21, 22, 23, 24, 25, 26, 29, 30, 31, 32, 33, 34, 35, 38, 39, 40,
            41, 42, 43, 44};

    private final GenClansPlugin plugin;
    private Cfg cfg;
    /** viewer -> member being managed (Team Members tab). */
    private final Map<UUID, UUID> managing = new HashMap<>();
    /** viewer -> another team shown read only in Team Members. */
    private final Map<UUID, UUID> viewing = new HashMap<>();
    /** viewer -> sub tab of Team Upgrades &amp; Management (0 shop, 1 management). */
    private final Map<UUID, Integer> subTab = new HashMap<>();
    /** viewer -> open cosmetic category. */
    private final Map<UUID, String> cosmetic = new HashMap<>();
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
        cfg = Cfg.load(plugin, "team-menu.yml");
        TeamTag.configure(this::tagOf);
    }

    /** Registers the tabs; returns the instance (to reload / unregister), {@code null} on failure. */
    public static ClanTabs register(GenClansPlugin plugin) {
        ClanTabs t = new ClanTabs(plugin);
        String group = t.cfg.str("group", GROUP);
        GenMenuApi.registerTab(group, t.new Members());
        GenMenuApi.registerTab(group, t.new Manage());
        GenMenuApi.registerTab(group, t.new Logs());
        GenMenuApi.registerTab(group, t.new Cosmetics());
        plugin.clanVault().rowsResolver(t::vaultRows);
        return t;
    }

    public void unregister() {
        for (String id : IDS) GenMenuApi.unregisterTab(id);
        plugin.clanVault().rowsResolver(null);
        TeamTag.configure(null);
    }

    /** Team Members showing another team (read only). */
    public boolean view(Player p, UUID clan) {
        ClanData own = clan(p);
        if (own != null && own.uuid().equals(clan)) viewing.remove(p.getUniqueId());
        else viewing.put(p.getUniqueId(), clan);
        managing.remove(p.getUniqueId());
        return GenMenuApi.openTab(p, "team-members");
    }

    // ------------------------------------------------------------------ helpers

    private ClanData clan(Player p) {
        return plugin.manager().of(p.getUniqueId());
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

    private ItemStack glass(Material m) {
        return Icons.filler(m);
    }

    private String vices(ClanData c) {
        List<String> vices = new ArrayList<>();
        for (UUID v : c.withRole(ClanRole.VICE)) vices.add(Names.of(v));
        return vices.isEmpty() ? cfg.str("none", "None") : String.join(", ", vices);
    }

    /** {points, place} of the Weekly Top (GenEvents), else the GenClans points and rank. */
    private long[] standing(ClanData c) {
        long[] s = GenMenuApi.teamStanding(c.uuid());
        if (s != null) return s;
        List<ClanData> all = new ArrayList<>(plugin.manager().clans());
        all.sort((a, b) -> Long.compare(b.points(), a.points()));
        return new long[]{c.points(), all.indexOf(c) + 1};
    }

    private static long profileLong(UUID id, String key) {
        String v = GenMenuApi.profile(id, key);
        try {
            return v == null ? 0 : Long.parseLong(v.trim());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    // ------------------------------------------------------------------ vault rows

    private int maxRows() {
        return Math.max(1, Math.min(6, plugin.genSettings().vaultRows()));
    }

    public int vaultRows(UUID clan) {
        return (int) Math.min(maxRows(), cfg.integer("vault.start-rows", 1) + profileLong(clan, VAULT_ROWS));
    }

    /** "Are you sure?" (GenCore confirm prompt) then buy a vault row. */
    private void askRow(Player p, ClanData c, MenuTab.Pane pane) {
        if (!Managers.manages(c, p.getUniqueId())) {
            plugin.messages().send(p, "error-no-permission");
            return;
        }
        if (vaultRows(c.uuid()) >= maxRows()) return;
        pane.confirm("buy", cfg.str("vault.confirm-item", "&#00D19EVault Row"),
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

    // ------------------------------------------------------------------ Team Members

    final class Members implements MenuTab {
        @Override
        public String id() {
            return "team-members";
        }

        @Override
        public ItemStack icon(Player viewer) {
            return ClanTabs.this.icon("tabs.members", Material.WHITE_BANNER);
        }

        @Override
        public String title(Player viewer) {
            return cfg.str("tabs.members.title", "Team Members");
        }

        @Override
        public void left(Player viewer) {
            viewing.remove(viewer.getUniqueId());
        }

        @Override
        public void render(Player viewer, int page, Pane pane) {
            UUID me = viewer.getUniqueId();
            ClanData own = clan(viewer);
            UUID other = viewing.get(me);
            ClanData shown = other == null ? null : plugin.manager().clan(other);
            if (other != null && (shown == null || (own != null && own.uuid().equals(other)))) {
                viewing.remove(me);
                shown = null;
            }
            boolean readOnly = shown != null;
            ClanData c = readOnly ? shown : own;
            if (c == null) {
                renderNoClan(viewer, pane);
                return;
            }
            UUID target = managing.get(me);
            if (!readOnly && target != null && c.isMember(target) && !target.equals(me)) {
                renderManage(viewer, c, target, pane);
                return;
            }
            managing.remove(me);
            pane.slot(5, overview(c), null);
            List<ClanData.Member> members = new ArrayList<>(c.members());
            members.sort(Comparator.<ClanData.Member>comparingInt(m -> m.role().ordinal())
                    .thenComparing(m -> Names.of(m.player()).toLowerCase()));
            boolean manager = !readOnly && Managers.manages(c, me);
            for (int i = 0; i < MEMBER_SLOTS.length; i++) {
                if (i >= members.size()) {
                    pane.slot(MEMBER_SLOTS[i], glass(Material.GRAY_STAINED_GLASS_PANE), null);
                    continue;
                }
                UUID u = members.get(i).player();
                List<String> lore = new ArrayList<>(Text.fill(cfg.list("member.lore"),
                        "role", role(members.get(i).role()), "kd", kd(u),
                        "kills", Numbers.grouped(stat(u, "kills")), "deaths", Numbers.grouped(stat(u, "deaths")),
                        "points", Numbers.grouped(members.get(i).contribution()),
                        "streak", GenMenuApi.profile(u, "ks.current") == null ? "0" : GenMenuApi.profile(u, "ks.current"),
                        "highest", Numbers.grouped(stat(u, "highest-killstreak"))));
                boolean canManage = manager && !u.equals(me);
                if (canManage) lore.addAll(cfg.list("member.lore-manage"));
                pane.slot(MEMBER_SLOTS[i], head(u, Text.fill(cfg.str("member.name", "&#5FE0E0%player%"),
                        "player", Names.of(u)), lore), click -> {
                    if (!canManage || !click.isShiftClick()) return;
                    managing.put(me, u);
                    pane.redraw();
                });
            }
            if (readOnly) {
                pane.slot(48, ClanTabs.this.icon("back-to-top", Material.ARROW), click -> {
                    viewing.remove(me);
                    pane.openTab("team-top");
                });
                return;
            }
            int rows = vaultRows(c.uuid());
            pane.slot(39, ClanTabs.this.icon("vault", Material.CHEST, "rows", rows, "max", maxRows(),
                    "price", Numbers.grouped(cfg.longValue("vault.row-price-xu", 250))), click -> {
                if (click == ClickType.RIGHT) askRow(viewer, c, pane);
                else if (click == ClickType.LEFT) closed(viewer, () -> plugin.clanVault().open(viewer));
            });
            pane.slot(41, ClanTabs.this.icon("cores", Material.SEA_LANTERN), click -> {
                if (click == ClickType.LEFT) pane.openTab(cfg.str("cores.tab", "shop:utility+turrets"));
            });
            pane.slot(42, ClanTabs.this.icon("beacon", Material.BEACON), click -> {
                if (click == ClickType.LEFT) pane.openTab(cfg.str("beacon.tab", "shop:utility+turrets"));
            });
            long shield = GenMenuApi.shieldLeft(c.uuid());
            pane.slot(43, ClanTabs.this.icon("shield", Material.SHIELD,
                    "status", cfg.str(shield > 0 ? "shield.active" : "shield.inactive", shield > 0 ? "ACTIVE" : "INACTIVE"),
                    "remaining", shield > 0 ? GenMenuApi.duration(shield) : cfg.str("none", "None")), click -> {
                if (click == ClickType.LEFT) closed(viewer, () -> GenMenuApi.openShield(viewer));
            });
        }

        private ItemStack overview(ClanData c) {
            int online = 0;
            long kills = 0;
            long deaths = 0;
            for (ClanData.Member m : c.members()) {
                if (Bukkit.getPlayer(m.player()) != null) online++;
                kills += stat(m.player(), "kills");
                deaths += stat(m.player(), "deaths");
            }
            long[] s = standing(c);
            return head(c.leader(), Text.fill(cfg.str("overview.name", "&#55D8FFTeam Overview &#B6B2B5&o(%clan%)"),
                    "clan", c.name().plain()), Text.fill(cfg.list("overview.lore"),
                    "clan", c.name().plain(), "leader", Names.of(c.leader()), "vices", vices(c),
                    "kills", Numbers.grouped(kills), "deaths", Numbers.grouped(deaths),
                    "position", s[1] <= 0 ? "-" : Numbers.grouped(s[1]), "points", Numbers.grouped(s[0]),
                    "trophies", Numbers.grouped(profileLong(c.uuid(), "trophies")),
                    "online", online, "offline", c.size() - online, "members", c.size(), "slots", c.maxMembers()));
        }

        private void renderManage(Player viewer, ClanData c, UUID target, Pane pane) {
            UUID me = viewer.getUniqueId();
            boolean leader = c.leader().equals(me);
            boolean canKick = plugin.manager().can(c, me, RolePermission.KICK_MEMBERS);
            ClanData.Member m = c.member(target);
            pane.slot(5, head(target, Text.fill(cfg.str("manage.name", "&#5FE0E0%player%"), "player", Names.of(target)),
                    Text.fill(cfg.list("manage.lore"), "role", role(m.role()), "kd", kd(target),
                            "points", Numbers.grouped(m.contribution()))), null);
            if (leader) {
                pane.slot(21, ClanTabs.this.icon("manage.promote", Material.LIME_DYE), click -> {
                    plugin.actions().setRole(viewer, target, ClanRole.VICE);
                    pane.redraw();
                });
                pane.slot(22, ClanTabs.this.icon("manage.demote", Material.ORANGE_DYE), click -> {
                    plugin.actions().setRole(viewer, target, ClanRole.MEMBER);
                    pane.redraw();
                });
                pane.slot(23, ClanTabs.this.icon("manage.transfer", Material.GOLDEN_HELMET), click -> {
                    if (click != ClickType.SHIFT_LEFT) return;
                    managing.remove(me);
                    closed(viewer, () -> plugin.actions().setRole(viewer, target, ClanRole.LEADER));
                });
            }
            if (leader || (canKick && m.role() == ClanRole.MEMBER)) {
                pane.slot(25, ClanTabs.this.icon("manage.kick", Material.BARRIER), click -> {
                    if (click != ClickType.SHIFT_RIGHT) return;
                    managing.remove(me);
                    closed(viewer, () -> plugin.actions().kick(viewer, target, true));
                });
            }
            pane.slot(48, ClanTabs.this.icon("manage.back", Material.ARROW), click -> {
                managing.remove(me);
                pane.redraw();
            });
        }

        private void renderNoClan(Player viewer, Pane pane) {
            pane.slot(5, ClanTabs.this.icon("create", Material.WHITE_BANNER), click ->
                    closed(viewer, () -> plugin.actions().startCreate(viewer, null)));
            List<InviteManager.Invite> invites = plugin.manager().invites().forPlayer(viewer.getUniqueId());
            int i = 0;
            for (InviteManager.Invite inv : invites) {
                if (i >= MEMBER_SLOTS.length) break;
                ClanData from = plugin.manager().clan(inv.clan());
                if (from == null) continue;
                pane.slot(MEMBER_SLOTS[i++], ClanTabs.this.icon("invite-from", Material.PAPER,
                        "clan", from.name().ampersand(), "inviter", Names.of(inv.inviter())), click -> {
                    if (click == ClickType.LEFT) plugin.actions().accept(viewer, from);
                    else if (click == ClickType.RIGHT) plugin.actions().deny(viewer, from);
                    else return;
                    pane.redraw();
                });
            }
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
            return ClanTabs.this.icon("tabs.manage", Material.REPEATER);
        }

        @Override
        public String title(Player viewer) {
            int sub = subTab.getOrDefault(viewer.getUniqueId(), 0);
            return cfg.str(sub == 0 ? "tabs.manage.title-shop" : "tabs.manage.title-management",
                    sub == 0 ? "Team Shop" : "Team Management");
        }

        @Override
        public void render(Player viewer, int page, Pane pane) {
            UUID me = viewer.getUniqueId();
            int sub = subTab.getOrDefault(me, 0);
            String[] keys = {"shop", "management"};
            Material[] mats = {Material.CRAFTER, Material.REPEATER};
            for (int i = 0; i < keys.length; i++) {
                int index = i;
                pane.slot(2 + i, ClanTabs.this.icon("sub-tabs." + keys[i], mats[i]), click -> {
                    if (sub == index) return;
                    subTab.put(me, index);
                    pane.redraw();
                });
            }
            for (int slot = 11; slot <= 17; slot++) {
                pane.slot(slot, glass(slot - 11 == sub ? Material.LIME_STAINED_GLASS_PANE
                        : Material.GRAY_STAINED_GLASS_PANE), null);
            }
            pane.slot(50, ClanTabs.this.icon("information", Material.BOOK), null);
            ClanData c = clan(viewer);
            if (c == null) {
                pane.slot(32, noClan(), null);
                return;
            }
            if (sub == 0) renderShop(viewer, c, pane);
            else renderManagement(viewer, c, pane);
        }

        private void renderShop(Player viewer, ClanData c, Pane pane) {
            int slots = c.maxMembers();
            double price = plugin.genSettings().nextSlotPrice(slots);
            int extra = plugin.genSettings().maxSlots(slots) - slots;
            double balance = GenMenuApi.money().balance(viewer);
            boolean max = price < 0;
            boolean afford = !max && balance >= price;
            List<String> lore = new ArrayList<>(Text.fill(cfg.list("slots.lore"), "extra", extra,
                    "price", max ? "-" : Numbers.money(price), "balance", Numbers.money(balance)));
            lore.addAll(cfg.list(max ? "slots.lore-max" : afford ? "slots.lore-buy" : "slots.lore-poor"));
            pane.slot(32, Icons.of(Icons.material(cfg.str("slots.material", "BLAST_FURNACE"), Material.BLAST_FURNACE),
                    cfg.str("slots.name", "&f+1 &#FFCC4DTeam Member Slot"), lore), click -> {
                if (click != ClickType.LEFT || max) return;
                if (!afford) {
                    viewer.sendMessage(Text.color(cfg.str("slots.poor-message", "&#FF6B6B✘ Bạn không đủ tiền")));
                    return;
                }
                pane.confirm("buy", cfg.str("slots.confirm-item", "&#FFCC4D+1 Team Member Slot"), Numbers.money(price),
                        () -> {
                            plugin.genActions().upgradeSlots(viewer);
                            pane.redraw();
                        });
            });
        }

        private void renderManagement(Player viewer, ClanData c, Pane pane) {
            UUID me = viewer.getUniqueId();
            boolean manages = Managers.manages(c, me);
            String pvp = cfg.str(c.friendlyFire() ? "settings.on" : "settings.off", c.friendlyFire() ? "ON" : "OFF");
            pane.slot(20, ClanTabs.this.icon("settings.info", Material.WHITE_BANNER, "clan", c.name().ampersand(),
                    "key", c.key(),
                    "description", c.description().isEmpty() ? cfg.str("settings.no-description", "-") : c.description(),
                    "pvp", pvp, "allies", c.allies().size(), "max", plugin.genSettings().allyMax()), null);
            pane.slot(21, ClanTabs.this.icon("settings.rename", Material.NAME_TAG), click ->
                    closed(viewer, () -> plugin.actions().startRename(viewer)));
            pane.slot(22, ClanTabs.this.icon("settings.description", Material.WRITABLE_BOOK), click ->
                    closed(viewer, () -> plugin.actions().startDescription(viewer)));
            pane.slot(23, ClanTabs.this.icon("settings.pvp", Material.IRON_SWORD, "pvp", pvp), click -> {
                plugin.actions().toggleFriendlyFire(viewer);
                pane.redraw();
            });
            pane.slot(24, ClanTabs.this.icon("settings.chat", Material.PAPER), null);
            pane.slot(25, ClanTabs.this.icon("allies.invite", Material.TOTEM_OF_UNDYING, "max",
                    plugin.genSettings().allyMax()), click -> closed(viewer, () ->
                    plugin.messages().send(viewer, "ally-how-to", "max", plugin.genSettings().allyMax())));
            if (c.leader().equals(me)) {
                pane.slot(26, ClanTabs.this.icon("settings.disband", Material.TNT), click -> {
                    if (click == ClickType.SHIFT_LEFT) closed(viewer, () -> plugin.actions().disband(viewer));
                });
            } else {
                pane.slot(26, ClanTabs.this.icon("settings.leave", Material.OAK_DOOR), click -> {
                    if (click == ClickType.SHIFT_LEFT) closed(viewer, () -> plugin.actions().leave(viewer));
                });
            }
            // row 3 = allies, row 4 = alliance requests
            int i = 29;
            for (UUID id : List.copyOf(c.allies())) {
                ClanData a = plugin.manager().clan(id);
                if (a == null || i > 35) continue;
                List<String> lore = new ArrayList<>(Text.fill(cfg.list("allies.lore"), "leader", Names.of(a.leader()),
                        "members", a.size(), "slots", a.maxMembers()));
                if (manages) lore.addAll(cfg.list("allies.lore-manage"));
                pane.slot(i++, head(a.leader(), a.name().ampersand(), lore), click -> {
                    if (click == ClickType.SHIFT_RIGHT && manages) closed(viewer, () -> plugin.genActions().remove(viewer, a.key()));
                });
            }
            i = 38;
            for (UUID id : plugin.allies().incoming(c.uuid())) {
                ClanData from = plugin.manager().clan(id);
                if (from == null || i > 44) continue;
                List<String> lore = new ArrayList<>(Text.fill(cfg.list("allies.request-lore"),
                        "leader", Names.of(from.leader()), "members", from.size()));
                if (manages) lore.addAll(cfg.list("allies.request-manage"));
                pane.slot(i++, Icons.of(Material.PAPER, from.name().ampersand(), lore), click -> {
                    if (!manages) return;
                    if (click == ClickType.LEFT) plugin.genActions().accept(viewer, from.key());
                    else if (click == ClickType.RIGHT) plugin.genActions().deny(viewer, from.key());
                    else return;
                    pane.redraw();
                });
            }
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
            return ClanTabs.this.icon("tabs.logs", Material.BOOK);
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
            pane.footer(1, Icons.of(Material.HOPPER, cfg.str("logs.filter.name", "&#DB9BFFLogs Filter"), lore), click -> {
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

    // ------------------------------------------------------------------ Team Cosmetics

    /** Profile keys (on the clan's uuid) of the chosen cosmetics. */
    private static String cosKey(String category) {
        return "cos." + category;
    }

    private String chosen(UUID clan, String category) {
        String v = GenMenuApi.profile(clan, cosKey(category));
        List<String> ids = cfg.keys("cosmetics." + category + ".options");
        if (v != null && ids.contains(v)) return v;
        String def = cfg.str("cosmetics." + category + ".default", "");
        return ids.contains(def) ? def : ids.isEmpty() ? "" : ids.get(0);
    }

    private String tag(String plainName, String tagColor, String bracketColor, String symbol) {
        String base = "cosmetics.";
        String tc = cfg.str(base + "tag-color.options." + tagColor + ".color", "&f");
        String bc = cfg.str(base + "bracket-color.options." + bracketColor + ".color", "&8");
        String open = cfg.str(base + "bracket-symbol.options." + symbol + ".open", "[");
        String close = cfg.str(base + "bracket-symbol.options." + symbol + ".close", "]");
        return bc + open + tc + plainName + bc + close;
    }

    /** The team tag of a clan with its cosmetics ({@code %genclans_tag%}). */
    private String tagOf(UUID clan, String plainName) {
        return tag(plainName, chosen(clan, "tag-color"), chosen(clan, "bracket-color"), chosen(clan, "bracket-symbol"));
    }

    final class Cosmetics implements MenuTab {
        private static final List<String> CATEGORIES = List.of("tag-color", "bracket-color", "bracket-symbol",
                "banner");
        private static final int[] CATEGORY_SLOTS = {21, 22, 24, 25};

        @Override
        public String id() {
            return "team-cosmetics";
        }

        @Override
        public ItemStack icon(Player viewer) {
            return ClanTabs.this.icon("tabs.cosmetics", Material.CAKE);
        }

        @Override
        public String title(Player viewer) {
            return cfg.str("tabs.cosmetics.title", "Team Cosmetics");
        }

        @Override
        public void left(Player viewer) {
            cosmetic.remove(viewer.getUniqueId());
        }

        @Override
        public void render(Player viewer, int page, Pane pane) {
            UUID me = viewer.getUniqueId();
            ClanData c = clan(viewer);
            String open = cosmetic.get(me);
            pane.slot(5, ClanTabs.this.icon("cosmetics.info", Material.BOOK, "tag",
                    c == null ? cfg.str("none", "None") : tagOf(c.uuid(), c.name().plain())), null);
            if (c == null) {
                pane.slot(23, noClan(), null);
                return;
            }
            if (open == null || !CATEGORIES.contains(open) || open.equals("banner")) {
                for (int i = 0; i < CATEGORIES.size(); i++) {
                    String cat = CATEGORIES.get(i);
                    pane.slot(CATEGORY_SLOTS[i], ClanTabs.this.icon("cosmetics." + cat, Material.PAPER,
                            "count", cfg.keys("cosmetics." + cat + ".options").size()), click -> {
                        if (click != ClickType.LEFT) return;
                        if (cat.equals("banner")) {
                            viewer.sendMessage(Text.color(cfg.str("cosmetics.banner.soon",
                                    "&#FFD24CBanner của team sẽ có trong bản sau.")));
                            return;
                        }
                        cosmetic.put(me, cat);
                        pane.redraw();
                    });
                }
                return;
            }
            renderOptions(viewer, c, open, pane);
        }

        private void renderOptions(Player viewer, ClanData c, String category, Pane pane) {
            UUID me = viewer.getUniqueId();
            boolean manages = Managers.manages(c, me);
            String current = chosen(c.uuid(), category);
            String tc = chosen(c.uuid(), "tag-color");
            String bc = chosen(c.uuid(), "bracket-color");
            String sym = chosen(c.uuid(), "bracket-symbol");
            String name = c.name().plain();
            List<String> ids = cfg.keys("cosmetics." + category + ".options");
            for (int i = 0; i < ids.size() && i < OPTION_SLOTS.length; i++) {
                String id = ids.get(i);
                String path = "cosmetics." + category + ".options." + id;
                String preview = switch (category) {
                    case "tag-color" -> tag(name, id, bc, sym);
                    case "bracket-color" -> tag(name, tc, id, sym);
                    default -> tag(name, tc, bc, id);
                };
                boolean selected = id.equals(current);
                List<String> lore = new ArrayList<>(Text.fill(cfg.list("cosmetics.option.lore"), "preview", preview));
                lore.addAll(cfg.list(selected ? "cosmetics.option.selected"
                        : manages ? "cosmetics.option.click" : "cosmetics.option.no-permission"));
                ItemStack item = Icons.of(Icons.material(cfg.str(path + ".material", "PAPER"), Material.PAPER),
                        Text.fill(cfg.str("cosmetics.option.name", "%name%"), "name",
                                cfg.str(path + ".name", id), "preview", preview), lore);
                if (selected) {
                    ItemMeta meta = item.getItemMeta();
                    meta.setEnchantmentGlintOverride(true);
                    item.setItemMeta(meta);
                }
                pane.slot(OPTION_SLOTS[i], item, click -> {
                    if (click != ClickType.LEFT || selected || !manages) return;
                    GenMenuApi.profile(c.uuid(), cosKey(category), id);
                    plugin.sounds().play(viewer, "ui-click");
                    pane.redraw();
                });
            }
            pane.slot(48, ClanTabs.this.icon("cosmetics.back", Material.ARROW), click -> {
                cosmetic.remove(me);
                pane.redraw();
            });
        }
    }
}
