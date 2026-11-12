package com.dex.genclans.gui;

import com.dex.genclans.GenClansPlugin;
import com.dex.genclans.clan.ClanSnapshot;
import org.bukkit.entity.Player;

/** Entry points that open the menus of §8.4. Main thread. */
public final class Guis {

    private final GenClansPlugin plugin;

    public Guis(GenClansPlugin plugin) {
        this.plugin = plugin;
    }

    /** {@code /clan}: the clan's main menu, or the clan list without a clan. */
    public void openMain(Player p) {
        if (com.dex.genclans.gencore.MainMenu.open(p, "team-members")) return;
        if (plugin.manager().of(p.getUniqueId()) == null) {
            openList(p);
            return;
        }
        new ClanMenu(plugin, p).open();
    }

    public void openList(Player p) {
        if (com.dex.genclans.gencore.MainMenu.open(p, "team-top")) return;
        new ClanListMenu(plugin, p).open();
    }

    public void openLeaderboard(Player p) {
        if (com.dex.genclans.gencore.MainMenu.open(p, "team-top")) return;
        new LeaderboardMenu(plugin, p).open();
    }

    public void openInvites(Player p) {
        if (com.dex.genclans.gencore.MainMenu.open(p, "team-members")) return;
        new InvitesMenu(plugin, p).open();
    }

    /** Preview of a clan; {@code back} reopens the menu it came from. */
    public void openPreview(Player p, ClanSnapshot clan, Runnable back) {
        if (com.dex.genclans.gencore.MainMenu.preview(plugin, p, clan.uuid())) return;
        new PreviewMenu(plugin, p, clan.uuid(), back).open();
    }

    public void openPreview(Player p, ClanSnapshot clan) {
        openPreview(p, clan, () -> openList(p));
    }

    public void openSettings(Player p) {
        if (com.dex.genclans.gencore.MainMenu.open(p, "team-manage")) return;
        new SettingsMenu(plugin, p).open();
    }

    /** The clan history (Minh Chủ / Phó Bang). */
    public void openHistory(Player p) {
        if (com.dex.genclans.gencore.MainMenu.open(p, "team-logs")) return;
        var clan = plugin.manager().of(p.getUniqueId());
        if (clan == null) {
            openList(p);
            return;
        }
        new ClanHistoryMenu(plugin, p, clan.uuid(), false).open();
    }

    /** The shield icons the clan can equip (clan settings). */
    public void openIcons(Player p) {
        // GenPvP: no clan shield icons (they needed ItemsAdder)
        if (com.dex.genclans.gencore.MainMenu.available()) {
            plugin.messages().send(p, "unknown-command");
            return;
        }
        new ClanIconMenu(plugin, p).open();
    }

    public void openFlag(Player p) {
        if (com.dex.genclans.gencore.MainMenu.available()) {
            plugin.messages().send(p, "unknown-command");
            return;
        }
        new FlagMakerMenu(plugin, p).open();
    }
}
