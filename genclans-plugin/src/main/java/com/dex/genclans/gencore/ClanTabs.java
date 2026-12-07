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
 *   <li>Team Logs (Team Cosmetics removed, B69)</li>
 * </ul>
 * GenEvents adds Team Top and Team Payouts. Only loaded when GenCore is installed.
 */
public final class ClanTabs {

    public static final String GROUP = "team";
    private static final List<String> IDS = List.of("team-members", "team-shop", "team-manage", "team-logs",
            "team-cosmetics");
    private static final String VAULT_ROWS = "vault-rows-bought";
    /** layouts.<name> of team-menu.yml (content 5 x 7) as slots of the default frame. */
    private com.dex.gencore.gui.Layout lay(String name) {
        return com.dex.gencore.gui.Layout.tab(cfg, "layouts." + name);
    }

    private int at(String name, char c) {
        return com.dex.gencore.gui.Layout.virtual(lay(name).slot(c));
    }

    private final GenClansPlugin plugin;
    private Cfg cfg;
    /** viewer -> member being managed (Team Members tab). */
    private final Map<UUID, UUID> managing = new HashMap<>();
    /** viewer -> another team shown read only in Team Members. */
    private final Map<UUID, UUID> viewing = new HashMap<>();
    /** viewer -> sub tab of Team Upgrades &amp; Management (0 shop, 1 management). */
    private final Map<UUID, Integer> subTab = new HashMap<>();
    /** "clan:PERMISSION:RoleKey" -> allowed, from the GenCore profile of the clan (read from any thread). */
    private final Map<String, Boolean> perms = new java.util.concurrent.ConcurrentHashMap<>();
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
        // menus/team-menu.yml (older: team-menu.yml in the folder root, moved once)
        java.io.File old = new java.io.File(plugin.getDataFolder(), "team-menu.yml");
        java.io.File now = new java.io.File(plugin.getDataFolder(), "menus/team-menu.yml");
        if (old.isFile() && !now.exists()) {
            try {
                java.nio.file.Files.createDirectories(now.getParentFile().toPath());
                java.nio.file.Files.move(old.toPath(), now.toPath());
            } catch (java.io.IOException ex) {
                plugin.getLogger().warning("Cannot move team-menu.yml to menus/: " + ex.getMessage());
            }
        }
        cfg = Cfg.load(plugin, "menus/team-menu.yml");
    }

    /** Registers the tabs; returns the instance (to reload / unregister), {@code null} on failure. */
    public static ClanTabs register(GenClansPlugin plugin) {
        ClanTabs t = new ClanTabs(plugin);
        String group = t.cfg.str("group", GROUP);
        GenMenuApi.registerTab(group, t.new Members());
        GenMenuApi.registerTab(group, t.new Manage());
        GenMenuApi.registerTab(group, t.new Logs());
        plugin.clanVault().rowsResolver(t::vaultRows);
        t.loadPermissions();
        plugin.manager().permissionOverride(t::override);
        // GenTutorial: no "open the menu" hint while the player types a clan name / invite in chat
        t.promptCheck = u -> plugin.prompts().isOpen(u);
        GenMenuApi.addChatPrompt(t.promptCheck);
        return t;
    }

    private java.util.function.Predicate<java.util.UUID> promptCheck;

    public void unregister() {
        if (promptCheck != null) GenMenuApi.removeChatPrompt(promptCheck);
        for (String id : IDS) GenMenuApi.unregisterTab(id);
        plugin.clanVault().rowsResolver(null);
        plugin.manager().permissionOverride(null);
    }

    /** Team Upgrades &amp; Management opened on Team Permissions ({@code /clan permissions}). */
    public boolean openPermissions(Player p) {
        subTab.put(p.getUniqueId(), 1);
        return GenMenuApi.openTab(p, "team-manage");
    }

    // ------------------------------------------------------------------ per-clan permissions (B69)

    private static String permKey(RolePermission perm, ClanRole role) {
        return "perm." + perm.name() + "." + role.key();
    }

    private void loadPermissions() {
        perms.clear();
        for (RolePermission perm : RolePermission.values()) {
            for (ClanRole role : ClanRole.values()) {
                if (role == ClanRole.LEADER) continue;
                String key = permKey(perm, role);
                GenMenuApi.profilesWith(key).forEach((clan, v) -> perms.put(clan + ":" + key, "1".equals(v)));
            }
        }
    }

    private Boolean override(UUID clan, ClanRole role, RolePermission perm) {
        return perms.get(clan + ":" + permKey(perm, role));
    }

    private void setPermission(UUID clan, ClanRole role, RolePermission perm, boolean on) {
        String key = permKey(perm, role);
        perms.put(clan + ":" + key, on);
        GenMenuApi.profile(clan, key, on ? "1" : "0");
    }

    /** Whether the viewer may switch a permission of a role: Team Permissions + a role below their own. */
    private boolean canToggle(ClanData c, UUID viewer, ClanRole role) {
        ClanRole own = c.roleOf(viewer);
        return own != null && role != ClanRole.LEADER && role.ordinal() > own.ordinal()
                && plugin.manager().can(c, viewer, RolePermission.MANAGE_PERMISSIONS);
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
        return vices.isEmpty() ? "&7" + cfg.str("none", "Không có") : String.join(", ", vices);
    }

    /** Lines starting with %center% get spaces in front so they sit in the middle of the widest other line. */
    static List<String> centered(List<String> lore) {
        int widest = 0;
        for (String l : lore) if (!l.startsWith("%center%")) widest = Math.max(widest, width(l));
        List<String> out = new ArrayList<>(lore.size());
        for (String l : lore) {
            if (!l.startsWith("%center%")) {
                out.add(l);
                continue;
            }
            String body = l.substring("%center%".length());
            int pad = Math.max(0, (widest - width(body)) / 2 / 4);
            out.add(" ".repeat(pad) + body);
        }
        return out;
    }

    /** Pixel width of a line in the Minecraft font (colour codes not counted, bold +1 per letter). */
    static int width(String line) {
        String s = line.replaceAll("(?i)&#[0-9a-f]{6}|&x(&[0-9a-f]){6}|§x(§[0-9a-f]){6}", "");
        int w = 0;
        boolean bold = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if ((ch == '&' || ch == '§') && i + 1 < s.length()) {
                char k = Character.toLowerCase(s.charAt(++i));
                if (k == 'l') bold = true;
                else if ("0123456789abcdefr".indexOf(k) >= 0) bold = false;
                continue;
            }
            int cw = switch (ch) {
                case 'i', '!', '.', ',', ':', ';', '|', '\'' -> 2;
                case 'l', '`' -> 3;
                case 't', 'I', '[', ']', ' ' -> 4;
                case 'f', 'k', '<', '>', '(', ')', '{', '}', '*', '"' -> 5;
                case '@', '~' -> 7;
                default -> 6;
            };
            w += cw + (bold && ch != ' ' ? 1 : 0);
        }
        return w;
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
        pane.confirm("buy", cfg.str("vault.confirm-item", "&#00D19EHàng kho bang"),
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
            return cfg.str("tabs.members.title", "Thành viên bang hội");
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
            pane.slot(at("members", 'O'), overview(c), null);
            int[] MEMBER_SLOTS = lay("members").virtualAll('M');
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
            if (com.dex.genclans.config.GenSettings.vaultOpen() && lay("members").slot('V') >= 0)
            pane.slot(at("members", 'V'), ClanTabs.this.icon("vault", Material.CHEST, "rows", rows, "max", maxRows(),
                    "price", Numbers.grouped(cfg.longValue("vault.row-price-xu", 250))), click -> {
                if (click == ClickType.RIGHT) askRow(viewer, c, pane);
                else if (click == ClickType.LEFT) closed(viewer, () -> plugin.clanVault().open(viewer));
            });
            // Đồng minh (owner 23/11/2026): everyone opens the ally menu, MANAGE_ALLIES manages it
            if (lay("members").slot('A') >= 0 && com.dex.genclans.config.GenSettings.alliesOpen()) {
                pane.slot(at("members", 'A'), ClanTabs.this.icon("ally", Material.BLUE_BANNER,
                        "count", c.allies().size(), "max", plugin.genSettings().allyMax(),
                        "requests", plugin.allies().incoming(c.uuid()).size()), click -> {
                    if (click == ClickType.LEFT) closed(viewer, () -> new com.dex.genclans.gui.AllyMenu(plugin, viewer).open());
                });
            }
            // cores: left click = shop for everyone; the Minh Chủ also opens the clan's cubes (teleport) with a right click
            boolean leader = me.equals(c.leader());
            ItemStack cores = ClanTabs.this.icon("cores", Material.SEA_LANTERN);
            if (leader) {
                List<String> lore = new ArrayList<>(cfg.list("cores.lore"));
                lore.addAll(cfg.list("cores.lore-leader"));
                cores = Icons.of(cores.getType(), cfg.str("cores.name", ""), lore);
            }
            pane.slot(at("members", 'C'), cores, click -> {
                if (click == ClickType.LEFT) pane.openTab(cfg.str("cores.tab", "shop:utility+turrets"));
                else if (click == ClickType.RIGHT && leader) closed(viewer, () -> new CubeMenu(plugin, viewer).open());
            });
            String home = c.home();
            String[] h = home.split(";");
            pane.slot(at("members", 'B'), ClanTabs.this.icon("home", Material.RED_BED, "home", h.length >= 4
                    ? (int) Math.floor(Double.parseDouble(h[1])) + " " + (int) Math.floor(Double.parseDouble(h[2])) + " "
                    + (int) Math.floor(Double.parseDouble(h[3]))
                    : cfg.str("home.none", "&cChưa đặt")), click -> {
                if (click == ClickType.LEFT) closed(viewer, () -> plugin.clanHome().teleport(viewer));
                else if (click == ClickType.RIGHT) closed(viewer, () -> plugin.clanHome().set(viewer));
            });
            long shield = GenMenuApi.shieldLeft(c.uuid());
            pane.slot(at("members", 'S'), ClanTabs.this.icon("shield", Material.SHIELD,
                    "status", cfg.str(shield > 0 ? "shield.active" : "shield.inactive", shield > 0 ? "ACTIVE" : "INACTIVE"),
                    "remaining", shield > 0 ? GenMenuApi.duration(shield) : cfg.str("none", "Không có")), click -> {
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
            List<String> lore = centered(Text.fill(cfg.list("overview.lore"),
                    "clan", c.name().ampersand(), "clan_plain", c.name().plain(), "leader", Names.of(c.leader()),
                    "vices", vices(c),
                    "kills", Numbers.grouped(kills), "deaths", Numbers.grouped(deaths),
                    "position", s[1] <= 0 ? "-" : Numbers.grouped(s[1]), "points", Numbers.grouped(s[0]),
                    "trophies", Numbers.grouped(profileLong(c.uuid(), "trophies")),
                    "renown", Numbers.grouped(c.points()),
                    "online", online, "offline", c.size() - online, "members", c.size(), "slots", c.maxMembers()));
            String name = Text.fill(cfg.str("overview.name", "%center%&8[%clan%&8]"),
                    "clan", c.name().ampersand(), "clan_plain", c.name().plain());
            if (name.startsWith("%center%")) {
                int widest = 0;
                for (String l : lore) widest = Math.max(widest, width(l));
                String body = name.substring("%center%".length());
                name = " ".repeat(Math.max(0, (widest - width(body)) / 2 / 4)) + body;
            }
            return head(c.leader(), name, lore);
        }

        private void renderManage(Player viewer, ClanData c, UUID target, Pane pane) {
            UUID me = viewer.getUniqueId();
            boolean leader = c.leader().equals(me);
            boolean canKick = plugin.manager().can(c, me, RolePermission.KICK_MEMBERS);
            ClanData.Member m = c.member(target);
            pane.slot(at("manage", 'H'), head(target, Text.fill(cfg.str("manage.name", "&#5FE0E0%player%"), "player", Names.of(target)),
                    Text.fill(cfg.list("manage.lore"), "role", role(m.role()), "kd", kd(target),
                            "points", Numbers.grouped(m.contribution()))), null);
            if (leader) {
                pane.slot(at("manage", 'P'), ClanTabs.this.icon("manage.promote", Material.LIME_DYE), click -> {
                    plugin.actions().setRole(viewer, target, ClanRole.VICE);
                    pane.redraw();
                });
                pane.slot(at("manage", 'D'), ClanTabs.this.icon("manage.demote", Material.ORANGE_DYE), click -> {
                    plugin.actions().setRole(viewer, target, ClanRole.MEMBER);
                    pane.redraw();
                });
                pane.slot(at("manage", 'T'), ClanTabs.this.icon("manage.transfer", Material.GOLDEN_HELMET), click -> {
                    if (click != ClickType.SHIFT_LEFT) return;
                    managing.remove(me);
                    closed(viewer, () -> plugin.actions().setRole(viewer, target, ClanRole.LEADER));
                });
            }
            if (leader || (canKick && m.role() == ClanRole.MEMBER)) {
                pane.slot(at("manage", 'K'), ClanTabs.this.icon("manage.kick", Material.BARRIER), click -> {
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
            pane.slot(at("no-clan", 'C'), ClanTabs.this.icon("create", Material.WHITE_BANNER), click ->
                    closed(viewer, () -> plugin.actions().startCreate(viewer, null)));
            List<InviteManager.Invite> invites = plugin.manager().invites().forPlayer(viewer.getUniqueId());
            int[] MEMBER_SLOTS = lay("no-clan").virtualAll('I');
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
            return cfg.str(sub == 0 ? "tabs.manage.title-shop" : "tabs.manage.title-permissions",
                    sub == 0 ? "Cửa hàng bang hội" : "Quyền bang hội");
        }

        @Override
        public int pages(Player viewer) {
            if (subTab.getOrDefault(viewer.getUniqueId(), 0) == 0) return 1;
            int max = 1;
            for (String key : cfg.keys("permissions.list")) {
                max = Math.max(max, (int) cfg.integer("permissions.list." + key + ".page", 1));
            }
            return max;
        }

        @Override
        public boolean framePaging(Player viewer) {
            return false;
        }

        @Override
        public void render(Player viewer, int page, Pane pane) {
            UUID me = viewer.getUniqueId();
            int sub = subTab.getOrDefault(me, 0);
            String[] keys = {"shop", "management"};
            Material[] mats = {Material.CRAFTER, Material.REPEATER};
            var up = lay("upgrades");
            for (int i = 0; i < keys.length; i++) {
                int index = i;
                pane.slot(com.dex.gencore.gui.Layout.virtual(up.slot('S', i)), ClanTabs.this.icon("sub-tabs." + keys[i], mats[i]), click -> {
                    if (sub == index) return;
                    subTab.put(me, index);
                    pane.redraw();
                });
            }
            int[] bar = up.all('M');
            for (int m = 0; m < bar.length; m++) {
                // lit under the open sub tab
                boolean lit = up.slot('S', sub) >= 0 && bar[m] == up.slot('S', sub) + 7;
                pane.slot(com.dex.gencore.gui.Layout.virtual(bar[m]), glass(lit ? Material.LIME_STAINED_GLASS_PANE : Material.GRAY_STAINED_GLASS_PANE), null);
            }
            pane.slot(50, ClanTabs.this.icon(sub == 0 ? "information" : "permissions.information", Material.BOOK), null);
            ClanData c = clan(viewer);
            if (c == null) {
                pane.slot(com.dex.gencore.gui.Layout.virtual(up.slot('N')), noClan(), null);
                return;
            }
            if (!plugin.manager().can(c, me, com.dex.genclans.clan.RolePermission.OPEN_MANAGEMENT)) {
                pane.slot(com.dex.gencore.gui.Layout.virtual(up.slot('N')), ClanTabs.this.icon("no-access", Material.BARRIER), null);
                return;
            }
            if (sub == 0) renderShop(viewer, c, pane);
            else renderPermissions(viewer, c, page, pane);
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
            pane.slot(at("upgrades", 'N'), Icons.of(Icons.material(cfg.str("slots.material", "BLAST_FURNACE"), Material.BLAST_FURNACE),
                    cfg.str("slots.name", "&f+1 &#FFCC4Dchỗ thành viên"), lore), click -> {
                if (click != ClickType.LEFT || max) return;
                if (!afford) {
                    viewer.sendMessage(Text.color(Text.fill(cfg.str("slots.poor-message", "&#FF6B6B✘ Bạn không đủ tiền"),
                            "price", Numbers.money(price), "balance", Numbers.money(balance))));
                    return;
                }
                pane.confirm("buy", cfg.str("slots.confirm-item", "&#FFCC4D+1 chỗ thành viên"), Numbers.money(price),
                        () -> {
                            plugin.genActions().upgradeSlots(viewer, false);
                            pane.redraw();
                        });
            });
        }

        /** Pika Team Permissions: one item per permission (permissions.list), a click opens its role menu. */
        private void renderPermissions(Player viewer, ClanData c, int page, Pane pane) {
            for (String key : cfg.keys("permissions.list")) {
                RolePermission perm = RolePermission.parse(key).orElse(null);
                String path = "permissions.list." + key;
                if (perm == null || cfg.integer(path + ".page", 1) - 1 != page) continue;
                // alliances closed: no "Quản lý đồng minh" permission to set
                if (perm == RolePermission.MANAGE_ALLIES && !com.dex.genclans.config.GenSettings.alliesOpen()) continue;
                if (perm == RolePermission.USE_VAULT && !com.dex.genclans.config.GenSettings.vaultOpen()) continue;
                List<String> lore = new ArrayList<>(cfg.list("permissions.item.lore-top"));
                lore.addAll(cfg.list(path + ".description"));
                lore.addAll(cfg.list("permissions.item.lore-bottom"));
                ItemStack item = Icons.of(Icons.material(cfg.str(path + ".material", "PAPER"), Material.PAPER),
                        Text.fill(cfg.str("permissions.item.name", "&e&l%name%"), "name", cfg.str(path + ".name", key)),
                        lore);
                String texture = cfg.str(path + ".texture", "");
                if (!texture.isEmpty()) item = Icons.texture(item, texture);
                pane.slot((int) cfg.integer(path + ".slot", 21), item, click -> {
                    if (click == ClickType.LEFT || click == ClickType.RIGHT) {
                        new PermissionMenu(viewer, c.uuid(), perm, path).open();
                    }
                });
            }
            int pages = pages(viewer);
            if (page > 0) {
                pane.slot((int) cfg.integer("permissions.previous.slot", 46),
                        ClanTabs.this.icon("permissions.previous", Material.ARROW), click -> pane.page(page - 1));
            }
            if (page < pages - 1) {
                pane.slot((int) cfg.integer("permissions.next.slot", 52),
                        ClanTabs.this.icon("permissions.next", Material.ARROW), click -> pane.page(page + 1));
            }
        }
    }

    // ------------------------------------------------------------------ one permission (Pika: 4 rows)

    /** Roles of one permission: head + Has / No Permission dye per role, Go Back. The Leader is always on. */
    final class PermissionMenu extends com.dex.genclans.gui.Menu {
        private final UUID clan;
        private final RolePermission perm;
        private final String path;

        PermissionMenu(Player viewer, UUID clan, RolePermission perm, String path) {
            super(ClanTabs.this.plugin, viewer);
            this.clan = clan;
            this.perm = perm;
            this.path = path;
        }

        @Override
        protected Component title() {
            return Text.color(cfg.str(path + ".name", perm.name()));
        }

        @Override
        protected int rows() {
            return (int) cfg.integer("permission-menu.rows", 4);
        }

        private String plainRole(ClanRole r) {
            return cfg.str("permission-menu.role-names." + r.key(), plugin.roles().display(r));
        }

        @Override
        protected void draw() {
            ClanData c = plugin.manager().clan(clan);
            if (c == null || !c.isMember(viewer.getUniqueId())) {
                Bukkit.getScheduler().runTask(plugin, () -> viewer.closeInventory());
                return;
            }
            String base = "permission-menu.";
            for (ClanRole r : List.of(ClanRole.MEMBER, ClanRole.VICE, ClanRole.LEADER)) {
                String rp = base + "roles." + r.key();
                boolean on = plugin.manager().roleCan(c, r, perm);
                boolean toggle = canToggle(c, viewer.getUniqueId(), r);
                String role = plainRole(r);
                String state = cfg.str(on ? base + "state-on" : base + "state-off", on ? "Có quyền" : "Không có quyền");
                List<String> lore = new ArrayList<>(cfg.list(path + ".description"));
                lore.addAll(Text.fill(cfg.list(base + "head-lore"), "state", state));
                lore.addAll(cfg.list(r == ClanRole.LEADER ? base + "head-locked" : toggle ? base + "head-click"
                        : base + "head-no-access"));
                ItemStack head = Icons.of(Icons.material(cfg.str(rp + ".material", "PLAYER_HEAD"), Material.PLAYER_HEAD),
                        Text.fill(cfg.str(base + "head-name", "&e&l%role%"), "role", role), lore);
                String texture = cfg.str(rp + ".texture", "");
                if (!texture.isEmpty()) head = Icons.texture(head, texture);
                String tp = base + (on ? "toggle-on" : "toggle-off");
                ItemStack dye = Icons.of(Icons.material(cfg.str(tp + ".material", on ? "LIME_DYE" : "GRAY_DYE"),
                                on ? Material.LIME_DYE : Material.GRAY_DYE), cfg.str(tp + ".name", state),
                        Text.fill(cfg.list(tp + ".lore"), "role", role));
                java.util.function.Consumer<ClickType> click = type -> flip(r);
                set((int) cfg.integer(rp + ".head", 13), head, click);
                set((int) cfg.integer(rp + ".toggle", 22), dye, click);
            }
            set((int) cfg.integer(base + "back.slot", 31), Icons.of(cfg, base + "back", Material.RED_BED), type -> back());
        }

        private void flip(ClanRole r) {
            ClanData c = plugin.manager().clan(clan);
            if (c == null || r == ClanRole.LEADER) return;
            if (!canToggle(c, viewer.getUniqueId(), r)) {
                plugin.messages().send(viewer, "error-no-permission");
                return;
            }
            setPermission(clan, r, perm, !plugin.manager().roleCan(c, r, perm));
            refresh();
        }

        private void back() {
            subTab.put(viewer.getUniqueId(), 1);
            if (!GenMenuApi.openTab(viewer, "team-manage")) viewer.closeInventory();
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
            return cfg.str("tabs.logs.title", "Nhật ký bang hội");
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
                pane.content(lay("logs").middle('O'), noClan(), null);
                return;
            }
            UUID me = viewer.getUniqueId();
            int f = logFilter.getOrDefault(me, -1);
            List<String> filters = filters();
            String key = c.uuid() + ":" + f + ":" + page;
            Database.HistoryPage loaded = logs.get(me);
            if (loaded == null || !key.equals(logKey.get(me))) {
                pane.content(lay("logs").middle('O'), ClanTabs.this.icon("logs.loading", Material.CLOCK), null);
                load(viewer, c.uuid(), f, page, key, pane);
            } else {
                HistoryFormat format = new HistoryFormat(plugin.menus().menu("clan-history"), plugin.messages(),
                        plugin.roles(), plugin.icons(), plugin.pointsConfig().zone());
                int[] cells = lay("logs").all('O');
                int i = 0;
                for (Database.HistoryRow row : loaded.rows()) {
                    if (i >= PER_PAGE || i >= cells.length) break;
                    HistoryFormat.Sheet s = format.render(row);
                    pane.content(cells[i++], sheet(s), null);
                }
                if (loaded.rows().isEmpty()) pane.content(lay("logs").middle('O'), ClanTabs.this.icon("logs.empty", Material.BARRIER), null);
            }
            List<String> lore = new ArrayList<>(cfg.list("logs.filter.lore-top"));
            lore.add(Text.fill(cfg.str(f < 0 ? "logs.filter.line-selected" : "logs.filter.line", "%name%"),
                    "name", cfg.str("logs.filter.all", "Tất cả")));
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
}
