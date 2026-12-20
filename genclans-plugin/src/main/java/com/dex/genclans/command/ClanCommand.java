package com.dex.genclans.command;

import com.dex.genclans.GenClansPlugin;
import com.dex.genclans.api.ClanRole;
import com.dex.genclans.clan.ClanData;
import com.dex.genclans.clan.ClanSnapshot;
import com.dex.genclans.clan.InviteManager;
import com.dex.genclans.clan.Outcome;
import com.dex.genclans.clan.RolePermission;
import com.dex.genclans.util.Names;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** {@code /clan} (§9). */
public final class ClanCommand implements TabExecutor {

    static final List<String> SUBCOMMANDS = List.of("create", "disband", "invite", "uninvite", "accept", "deny",
            "invites", "leave", "kick", "setrole", "promote", "demote", "transfer", "rename", "description", "flag",
            "pvp", "chat", "permissions", "settings", "icons", "ally", "nangcap", "kho", "sethome", "delhome", "home", "lichsu", "info", "list", "top", "help", "member", "manage", "logs", "payouts");

    private final GenClansPlugin plugin;

    public ClanCommand(GenClansPlugin plugin) {
        this.plugin = plugin;
    }

    private ClanActions actions() {
        return plugin.actions();
    }

    private void usage(CommandSender to, String usage) {
        plugin.messages().send(to, "usage", "usage", usage);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("genclans.use")) {
            plugin.messages().send(sender, "no-permission");
            return true;
        }
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        // console-friendly sub-commands
        switch (sub) {
            case "help" -> {
                plugin.messages().sendList(sender, "help");
                return true;
            }
            case "info" -> {
                info(sender, args, label);
                return true;
            }
            case "list" -> {
                if (sender instanceof Player p) plugin.guis().openList(p);
                else actions().sendList(sender, args.length > 1 ? parsePage(args[1]) : 1);
                return true;
            }
            case "top" -> {
                if (sender instanceof Player p) plugin.guis().openLeaderboard(p);
                else actions().sendTop(sender);
                return true;
            }
            default -> {
            }
        }
        if (!(sender instanceof Player p)) {
            plugin.messages().send(sender, "player-only");
            return true;
        }
        switch (sub) {
            case "" -> plugin.guis().openMain(p);
            case "create" -> actions().startCreate(p,
                    args.length < 2 ? null : String.join(" ", Arrays.copyOfRange(args, 1, args.length)));
            case "disband" -> actions().disband(p);
            case "invite" -> {
                if (args.length < 2) actions().startInvite(p);
                else actions().invite(p, args[1]);
            }
            case "uninvite" -> {
                if (args.length < 2) usage(p, "/" + label + " uninvite <người chơi>");
                else actions().uninvite(p, args[1]);
            }
            case "accept", "join" -> actions().accept(p, args.length > 1 ? args[1] : null);
            case "deny" -> actions().deny(p, args.length > 1 ? args[1] : null);
            case "invites" -> plugin.guis().openInvites(p);
            case "leave" -> actions().leave(p);
            case "kick" -> {
                if (args.length < 2) usage(p, "/" + label + " kick <người chơi>");
                else actions().kick(p, args[1]);
            }
            case "setrole" -> {
                ClanRole role = args.length < 3 ? null : ClanRole.byKey(args[2]).orElse(null);
                if (role == null) usage(p, "/" + label + " setrole <người chơi> <MinhChu|PhoBang|ThanhVien>");
                else actions().setRole(p, args[1], role);
            }
            case "promote" -> roleShortcut(p, args, label, ClanRole.VICE);
            case "demote" -> roleShortcut(p, args, label, ClanRole.MEMBER);
            case "transfer" -> roleShortcut(p, args, label, ClanRole.LEADER);
            case "rename" -> actions().startRename(p);
            case "description", "desc" -> {
                if (args.length < 2) actions().startDescription(p);
                else actions().setDescription(p, String.join(" ", Arrays.copyOfRange(args, 1, args.length)));
            }
            case "flag" -> {
                ClanData clan = plugin.manager().of(p.getUniqueId());
                if (clan == null) actions().fail(p, Outcome.NOT_IN_CLAN);
                else if (!plugin.manager().can(clan, p.getUniqueId(), RolePermission.EDIT_FLAG)) {
                    actions().fail(p, Outcome.NO_PERMISSION);
                } else plugin.guis().openFlag(p);
            }
            case "pvp" -> actions().toggleFriendlyFire(p);
            case "chat" -> {
                if (args.length < 2) actions().toggleChatMode(p);
                else plugin.clanChat().send(p, String.join(" ", Arrays.copyOfRange(args, 1, args.length)));
            }
            case "permissions", "perms", "quyen" -> {
                if (plugin.manager().of(p.getUniqueId()) == null) actions().fail(p, Outcome.NOT_IN_CLAN);
                else plugin.guis().openSettings(p);
            }
            case "settings" -> {
                if (plugin.manager().of(p.getUniqueId()) == null) actions().fail(p, Outcome.NOT_IN_CLAN);
                else plugin.guis().openSettings(p);
            }
            case "lichsu", "history" -> {
                if (plugin.manager().of(p.getUniqueId()) == null) actions().fail(p, Outcome.NOT_IN_CLAN);
                else plugin.guis().openHistory(p);
            }
            case "icons", "icon" -> {
                if (plugin.manager().of(p.getUniqueId()) == null) actions().fail(p, Outcome.NOT_IN_CLAN);
                else plugin.guis().openIcons(p);
            }
            case "ally", "lienminh" -> ally(p, args);
            case "nangcap", "upgrade" -> plugin.genActions().upgradeSlots(p);
            case "kho", "vault" -> plugin.clanVault().open(p);
            // tabs of the GenPvP main menu (/clan alone = members, /clan top = top already)
            case "member", "members" -> plugin.guis().openMain(p);
            case "manage" -> {
                if (!com.dex.genclans.gencore.MainMenu.open(p, "team-manage")) plugin.guis().openSettings(p);
            }
            case "logs", "log" -> plugin.guis().openHistory(p);
            case "payouts", "payout" -> {
                if (!com.dex.genclans.gencore.MainMenu.open(p, "team-payouts")) plugin.guis().openMain(p);
            }
            case "sethome" -> plugin.clanHome().set(p);
            case "delhome" -> plugin.clanHome().delete(p);
            case "home" -> plugin.clanHome().teleport(p);
            default -> plugin.messages().send(p, "unknown-command");
        }
        return true;
    }

    static final List<String> ALLY_ACTIONS = List.of("accept", "deny", "remove", "chat");

    /**
     * {@code /clan ally} opens the alliance menu, {@code /clan ally <mã>} sends a request,
     * {@code /clan ally accept|deny [mã]} answers one, {@code /clan ally remove <mã>} ends an alliance,
     * {@code /clan ally chat} (old word chan still works) switches the alliance chat mode on / off.
     */
    private void ally(Player p, String[] args) {
        if (!com.dex.genclans.config.GenSettings.alliesOpen()) {
            plugin.messages().send(p, "ally-disabled");
            return;
        }
        if (plugin.manager().of(p.getUniqueId()) == null) {
            actions().fail(p, Outcome.NOT_IN_CLAN);
            return;
        }
        if (args.length < 2) {
            // Team Management is Pika's permission list now (B69): allies keep the GenClans ally menu
            new com.dex.genclans.gui.AllyMenu(plugin, p).open();
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        String key = args.length > 2 ? args[2] : null;
        switch (action) {
            case "chan", "chat" -> plugin.genActions().toggleAllyMode(p);
            case "accept" -> plugin.genActions().accept(p, key);
            case "deny" -> plugin.genActions().deny(p, key);
            case "remove", "huy" -> {
                if (key == null) usage(p, "/clan ally remove <mã bang>");
                else plugin.genActions().remove(p, key);
            }
            default -> plugin.genActions().request(p, args[1]);
        }
    }

    private void roleShortcut(Player p, String[] args, String label, ClanRole role) {
        if (args.length < 2) {
            usage(p, "/" + label + " " + args[0].toLowerCase(Locale.ROOT) + " <người chơi>");
            return;
        }
        actions().setRole(p, args[1], role);
    }

    private static int parsePage(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException ex) {
            return 1;
        }
    }

    /** {@code /clan info [clan|player]}: a clan key first, then a player name. */
    private void info(CommandSender sender, String[] args, String label) {
        ClanSnapshot clan;
        if (args.length < 2) {
            if (!(sender instanceof Player p)) {
                usage(sender, "/" + label + " info <mã lệnh|người chơi>");
                return;
            }
            clan = plugin.index().of(p.getUniqueId());
            if (clan == null) {
                actions().fail(p, Outcome.NOT_IN_CLAN);
                return;
            }
        } else {
            String arg = String.join(" ", Arrays.copyOfRange(args, 1, args.length)).replace("\"", "").trim();
            clan = KeyArgs.clan(plugin, arg);
            if (clan == null) {
                OfflinePlayer target = Names.known(args[1]);
                if (target != null) clan = plugin.index().of(target.getUniqueId());
            }
            if (clan == null) {
                plugin.messages().send(sender, "clan-not-found", "clan", arg);
                return;
            }
        }
        if (sender instanceof Player p && args.length >= 2) plugin.guis().openPreview(p, clan);
        else actions().sendInfo(sender, clan);
    }

    // ------------------------------------------------------------------ tab completion

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            List<String> subs = new ArrayList<>(SUBCOMMANDS);
            if (!com.dex.genclans.config.GenSettings.alliesOpen()) subs.remove("ally");
            if (!com.dex.genclans.config.GenSettings.vaultOpen()) subs.remove("kho");
            return KeyArgs.filter(subs, args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        Player p = sender instanceof Player pl ? pl : null;
        ClanData clan = p == null ? null : plugin.manager().of(p.getUniqueId());
        if (args.length == 2) {
            return switch (sub) {
                case "invite" -> {
                    List<String> names = new ArrayList<>();
                    for (Player o : Bukkit.getOnlinePlayers()) {
                        if (plugin.index().of(o.getUniqueId()) == null && (p == null || p.canSee(o))) names.add(o.getName());
                    }
                    yield KeyArgs.filter(names, args[1]);
                }
                case "uninvite" -> {
                    List<String> names = new ArrayList<>();
                    if (clan != null) {
                        for (InviteManager.Invite i : plugin.manager().invites().ofClan(clan.uuid())) names.add(Names.of(i.target()));
                    }
                    yield KeyArgs.filter(names, args[1]);
                }
                case "kick", "setrole", "promote", "demote", "transfer" -> {
                    List<String> names = new ArrayList<>();
                    if (clan != null) {
                        for (ClanData.Member m : clan.members()) {
                            if (!m.player().equals(p.getUniqueId())) names.add(Names.of(m.player()));
                        }
                    }
                    yield KeyArgs.filter(names, args[1]);
                }
                case "accept", "deny" -> {
                    List<String> keys = new ArrayList<>();
                    if (p != null) {
                        for (InviteManager.Invite i : plugin.manager().invites().forPlayer(p.getUniqueId())) {
                            ClanData c = plugin.manager().clan(i.clan());
                            if (c != null) keys.add(c.key());
                        }
                    }
                    yield KeyArgs.filter(keys, args[1]);
                }
                case "info" -> {
                    List<String> all = new ArrayList<>(KeyArgs.keys(plugin));
                    for (Player o : Bukkit.getOnlinePlayers()) all.add(o.getName());
                    yield KeyArgs.filter(all, args[1]);
                }
                case "ally", "lienminh" -> {
                    if (!com.dex.genclans.config.GenSettings.alliesOpen()) yield List.of();
                    List<String> all = new ArrayList<>(ALLY_ACTIONS);
                    for (String k : KeyArgs.keys(plugin)) if (clan == null || !k.equalsIgnoreCase(clan.key())) all.add(k);
                    yield KeyArgs.filter(all, args[1]);
                }
                default -> List.of();
            };
        }
        if (args.length == 3 && (sub.equals("ally") || sub.equals("lienminh")) && clan != null
                && com.dex.genclans.config.GenSettings.alliesOpen()) {
            List<String> keys = new ArrayList<>();
            String action = args[1].toLowerCase(Locale.ROOT);
            java.util.Collection<java.util.UUID> ids = action.equals("remove") ? clan.allies()
                    : plugin.allies().incoming(clan.uuid());
            for (java.util.UUID id : ids) {
                ClanData c = plugin.manager().clan(id);
                if (c != null) keys.add(c.key());
            }
            return KeyArgs.filter(keys, args[2]);
        }
        if (args.length == 3 && sub.equals("setrole")) return KeyArgs.filter(KeyArgs.ROLE_KEYS, args[2]);
        return List.of();
    }
}
