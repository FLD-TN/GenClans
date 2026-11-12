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
import com.dex.genclans.util.Names;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * The Clan group of GenCore's main menu (slot 9 item): GenClans draws its own tabs inside the menu frame - info and
 * settings, members, alliances, member slots, vault, ranking. Only loaded when GenCore is installed.
 */
public final class ClanTabs {

    public static final String GROUP = "clan";
    private static final List<String> IDS = List.of("clan-info", "clan-members", "clan-allies", "clan-slots",
            "clan-vault", "clan-top");

    private final GenClansPlugin plugin;
    private Cfg cfg;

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
        GenMenuApi.registerTab(group, t.new Info());
        GenMenuApi.registerTab(group, t.new Members());
        GenMenuApi.registerTab(group, t.new Allies());
        GenMenuApi.registerTab(group, t.new Slots());
        GenMenuApi.registerTab(group, t.new Vault());
        GenMenuApi.registerTab(group, t.new Top());
        return t;
    }

    public void unregister() {
        for (String id : IDS) GenMenuApi.unregisterTab(id);
    }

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

    /** Closes the menu first (chat prompts, confirm screens of GenClans). */
    private static void closed(Player p, Runnable r) {
        p.closeInventory();
        r.run();
    }

    // ------------------------------------------------------------------ info / settings

    final class Info implements MenuTab {
        @Override
        public String id() {
            return "clan-info";
        }

        @Override
        public ItemStack icon(Player viewer) {
            ClanData c = clan(viewer);
            return ClanTabs.this.icon("tabs.info", Material.WHITE_BANNER, "clan", c == null ? "-" : name(c));
        }

        @Override
        public String title(Player viewer) {
            return cfg.str("tabs.info.title", "Clan");
        }

        @Override
        public void render(Player viewer, int page, Pane pane) {
            ClanData c = clan(viewer);
            if (c == null) {
                renderNoClan(viewer, pane);
                return;
            }
            UUID me = viewer.getUniqueId();
            pane.content(3, ClanTabs.this.icon("info.clan", Material.WHITE_BANNER, "clan", name(c),
                    "key", c.key(), "leader", Names.of(c.leader()), "members", c.size(), "slots", c.maxMembers(),
                    "allies", c.allies().size(), "points", Numbers.grouped(c.points()),
                    "pvp", cfg.str(c.friendlyFire() ? "info.on" : "info.off", c.friendlyFire() ? "Bật" : "Tắt"),
                    "description", c.description().isEmpty() ? cfg.str("info.no-description", "-") : c.description()),
                    null);
            pane.content(15, ClanTabs.this.icon("info.rename", Material.NAME_TAG), click ->
                    closed(viewer, () -> plugin.actions().startRename(viewer)));
            pane.content(16, ClanTabs.this.icon("info.description", Material.WRITABLE_BOOK), click ->
                    closed(viewer, () -> plugin.actions().startDescription(viewer)));
            pane.content(17, ClanTabs.this.icon("info.pvp", Material.IRON_SWORD, "pvp",
                    cfg.str(c.friendlyFire() ? "info.on" : "info.off", "")), click -> {
                plugin.actions().toggleFriendlyFire(viewer);
                pane.redraw();
            });
            pane.content(18, ClanTabs.this.icon("info.icon", Material.SHIELD), click ->
                    closed(viewer, () -> plugin.guis().openIcons(viewer)));
            pane.content(19, ClanTabs.this.icon("info.flag", Material.LOOM), click -> {
                if (!plugin.manager().can(c, me, RolePermission.EDIT_FLAG)) {
                    plugin.messages().send(viewer, "error-no-permission");
                    return;
                }
                closed(viewer, () -> plugin.guis().openFlag(viewer));
            });
            pane.content(22, ClanTabs.this.icon("info.history", Material.BOOK), click ->
                    closed(viewer, () -> plugin.guis().openHistory(viewer)));
            pane.content(23, ClanTabs.this.icon("info.chat", Material.PAPER), null);
            if (c.leader().equals(me)) {
                pane.content(33, ClanTabs.this.icon("info.disband", Material.TNT), click -> {
                    if (click == ClickType.SHIFT_LEFT) closed(viewer, () -> plugin.actions().disband(viewer));
                });
            } else {
                pane.content(33, ClanTabs.this.icon("info.leave", Material.OAK_DOOR), click -> {
                    if (click == ClickType.SHIFT_LEFT) closed(viewer, () -> plugin.actions().leave(viewer));
                });
            }
        }

        private void renderNoClan(Player viewer, Pane pane) {
            pane.content(3, ClanTabs.this.icon("info.create", Material.WHITE_BANNER), click ->
                    closed(viewer, () -> plugin.actions().startCreate(viewer, null)));
            List<InviteManager.Invite> invites = plugin.manager().invites().forPlayer(viewer.getUniqueId());
            int i = 14;
            for (InviteManager.Invite inv : invites) {
                if (i >= 35) break;
                ClanData from = plugin.manager().clan(inv.clan());
                if (from == null) continue;
                pane.content(i++, ClanTabs.this.icon("info.invite", Material.PAPER, "clan", name(from),
                        "inviter", Names.of(inv.inviter())), click -> {
                    if (click == ClickType.LEFT) plugin.actions().accept(viewer, from);
                    else if (click == ClickType.RIGHT) plugin.actions().deny(viewer, from);
                    else return;
                    pane.redraw();
                });
            }
            pane.content(10, ClanTabs.this.icon("info.list", Material.SPYGLASS), click ->
                    closed(viewer, () -> plugin.guis().openList(viewer)));
        }
    }

    // ------------------------------------------------------------------ members

    final class Members implements MenuTab {
        @Override
        public String id() {
            return "clan-members";
        }

        @Override
        public ItemStack icon(Player viewer) {
            ClanData c = clan(viewer);
            return ClanTabs.this.icon("tabs.members", Material.PLAYER_HEAD, "members", c == null ? 0 : c.size(),
                    "slots", c == null ? 0 : c.maxMembers());
        }

        @Override
        public String title(Player viewer) {
            return cfg.str("tabs.members.title", "Thành viên");
        }

        @Override
        public void render(Player viewer, int page, Pane pane) {
            ClanData c = clan(viewer);
            if (c == null) {
                pane.content(17, ClanTabs.this.icon("no-clan", Material.BARRIER), null);
                return;
            }
            UUID me = viewer.getUniqueId();
            boolean leader = c.leader().equals(me);
            boolean canKick = plugin.manager().can(c, me, RolePermission.KICK_MEMBERS);
            List<ClanData.Member> members = new ArrayList<>(c.members());
            members.sort(Comparator.<ClanData.Member>comparingInt(m -> m.role().ordinal())
                    .thenComparing(m -> Names.of(m.player()).toLowerCase()));
            int i = 0;
            for (ClanData.Member m : members) {
                if (i >= 28) break;
                UUID target = m.player();
                boolean online = Bukkit.getPlayer(target) != null;
                List<String> lore = new ArrayList<>(Text.fill(cfg.list("members.lore"), "role", role(m.role()),
                        "points", Numbers.grouped(m.contribution()),
                        "status", cfg.str(online ? "members.online" : "members.offline", "")));
                if (!target.equals(me)) {
                    if (leader) lore.addAll(cfg.list("members.lore-leader"));
                    else if (canKick && m.role() == ClanRole.MEMBER) lore.addAll(cfg.list("members.lore-kick"));
                }
                ItemStack head = Icons.of(Material.PLAYER_HEAD, Text.fill(cfg.str("members.name", "&f%player%"),
                        "player", Names.of(target)), lore);
                if (head.getItemMeta() instanceof SkullMeta sm) {
                    OfflinePlayer op = Bukkit.getOfflinePlayer(target);
                    sm.setOwningPlayer(op);
                    head.setItemMeta(sm);
                }
                pane.content(i++, head, click -> {
                    if (target.equals(me)) return;
                    switch (click) {
                        case SHIFT_RIGHT -> closed(viewer, () -> plugin.actions().kick(viewer, target, true));
                        case SHIFT_LEFT -> {
                            if (leader) closed(viewer, () -> plugin.actions().setRole(viewer, target, ClanRole.LEADER));
                        }
                        case LEFT -> {
                            if (leader) plugin.actions().setRole(viewer, target, ClanRole.VICE);
                            pane.redraw();
                        }
                        case RIGHT -> {
                            if (leader) plugin.actions().setRole(viewer, target, ClanRole.MEMBER);
                            pane.redraw();
                        }
                        default -> {
                        }
                    }
                });
            }
            if (plugin.manager().can(c, me, RolePermission.INVITE_MEMBERS)) {
                pane.footer(1, ClanTabs.this.icon("members.invite", Material.LIME_DYE,
                        "pending", plugin.manager().invites().ofClan(c.uuid()).size()), click ->
                        closed(viewer, () -> plugin.actions().startInvite(viewer)));
                pane.footer(2, ClanTabs.this.icon("members.pending", Material.PAPER,
                        "pending", plugin.manager().invites().ofClan(c.uuid()).size()), click ->
                        closed(viewer, () -> plugin.guis().openMain(viewer)));
            }
        }
    }

    // ------------------------------------------------------------------ alliances

    final class Allies implements MenuTab {
        @Override
        public String id() {
            return "clan-allies";
        }

        @Override
        public ItemStack icon(Player viewer) {
            ClanData c = clan(viewer);
            return ClanTabs.this.icon("tabs.allies", Material.TOTEM_OF_UNDYING, "allies",
                    c == null ? 0 : c.allies().size(), "max", plugin.genSettings().allyMax(),
                    "requests", c == null ? 0 : plugin.allies().incoming(c.uuid()).size());
        }

        @Override
        public String title(Player viewer) {
            return cfg.str("tabs.allies.title", "Liên minh");
        }

        @Override
        public void render(Player viewer, int page, Pane pane) {
            ClanData c = clan(viewer);
            if (c == null) {
                pane.content(17, ClanTabs.this.icon("no-clan", Material.BARRIER), null);
                return;
            }
            boolean manages = Managers.manages(c, viewer.getUniqueId());
            int i = 0;
            for (UUID id : List.copyOf(c.allies())) {
                ClanData a = plugin.manager().clan(id);
                if (a == null || i >= 14) continue;
                List<String> lore = new ArrayList<>(Text.fill(cfg.list("allies.lore"), "leader", Names.of(a.leader()),
                        "members", a.size(), "slots", a.maxMembers()));
                if (manages) lore.addAll(cfg.list("allies.lore-manage"));
                pane.content(i++, Icons.of(Material.WHITE_BANNER, name(a), lore), click -> {
                    if (click == ClickType.SHIFT_RIGHT && manages) {
                        closed(viewer, () -> plugin.genActions().remove(viewer, a.key()));
                    }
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
            pane.footer(1, ClanTabs.this.icon("allies.invite", Material.WRITABLE_BOOK, "max",
                    plugin.genSettings().allyMax()), click -> closed(viewer, () ->
                    plugin.messages().send(viewer, "ally-how-to", "max", plugin.genSettings().allyMax())));
        }
    }

    // ------------------------------------------------------------------ slots, vault, ranking

    final class Slots implements MenuTab {
        @Override
        public String id() {
            return "clan-slots";
        }

        @Override
        public ItemStack icon(Player viewer) {
            return ClanTabs.this.icon("tabs.slots", Material.EXPERIENCE_BOTTLE);
        }

        @Override
        public String title(Player viewer) {
            return cfg.str("tabs.slots.title", "Nâng slot");
        }

        @Override
        public void render(Player viewer, int page, Pane pane) {
            ClanData c = clan(viewer);
            if (c == null) {
                pane.content(17, ClanTabs.this.icon("no-clan", Material.BARRIER), null);
                return;
            }
            int slots = c.maxMembers();
            double price = plugin.genSettings().nextSlotPrice(slots);
            pane.content(17, ClanTabs.this.icon(price < 0 ? "slots.max" : "slots.buy", Material.EXPERIENCE_BOTTLE,
                    "slots", slots, "next", slots + 1, "max", plugin.genSettings().maxSlots(slots),
                    "price", price < 0 ? "-" : Numbers.money(price)), click -> {
                if (click == ClickType.LEFT && price >= 0) closed(viewer, () -> plugin.genActions().upgradeSlots(viewer));
            });
        }
    }

    final class Vault implements MenuTab {
        @Override
        public String id() {
            return "clan-vault";
        }

        @Override
        public ItemStack icon(Player viewer) {
            return ClanTabs.this.icon("tabs.vault", Material.BARREL);
        }

        @Override
        public String title(Player viewer) {
            return cfg.str("tabs.vault.title", "Kho clan");
        }

        @Override
        public void render(Player viewer, int page, Pane pane) {
        }

        @Override
        public Runnable direct(Player viewer) {
            return () -> plugin.clanVault().open(viewer);
        }
    }

    final class Top implements MenuTab {
        @Override
        public String id() {
            return "clan-top";
        }

        @Override
        public ItemStack icon(Player viewer) {
            return ClanTabs.this.icon("tabs.top", Material.SPYGLASS);
        }

        @Override
        public String title(Player viewer) {
            return cfg.str("tabs.top.title", "Danh sách clan");
        }

        @Override
        public void render(Player viewer, int page, Pane pane) {
        }

        @Override
        public Runnable direct(Player viewer) {
            return () -> plugin.guis().openList(viewer);
        }
    }
}
