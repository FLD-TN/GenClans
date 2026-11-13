package com.dex.genclans.gencore;

import com.dex.genclans.GenClansPlugin;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * GenPvP: GenClans has no menus of its own any more - every clan screen is a tab of GenCore's main menu (Team group)
 * and confirmations use GenCore's "Are you sure?" prompt. Without GenCore (tests, other servers) the old GenClans
 * menus are used.
 */
public final class MainMenu {

    private MainMenu() {
    }

    public static boolean available() {
        return Bukkit.getPluginManager().isPluginEnabled("GenCore");
    }

    /** Opens a tab of the main menu; false when GenCore is missing. */
    public static boolean open(Player p, String tabId) {
        if (!available()) return false;
        try {
            return com.dex.gencore.api.GenMenuApi.openTab(p, tabId);
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * GenCore's "Are you sure?" ({@code type} "clan": %item% = what is done, %cost% = to whom / which clan).
     * False when GenCore is missing (the caller then uses its own confirm menu).
     */
    public static boolean confirm(GenClansPlugin plugin, Player p, String what, String target, Runnable yes,
                                  Runnable no) {
        if (!available()) return false;
        try {
            com.dex.gencore.GenCorePlugin core = com.dex.gencore.GenCorePlugin.instance();
            if (core == null) return false;
            com.dex.gencore.gui.ConfirmMenu.ask(core, p, "clan", what, target, yes, null, no);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Team Upgrades &amp; Management on Team Permissions; false without GenCore. */
    public static boolean permissions(GenClansPlugin plugin, Player p) {
        if (!available() || plugin.clanTabs() == null) return false;
        try {
            return ((ClanTabs) plugin.clanTabs()).openPermissions(p);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Team Members showing another team (read only); false without GenCore. */
    public static boolean preview(GenClansPlugin plugin, Player p, java.util.UUID clan) {
        if (!available() || plugin.clanTabs() == null) return false;
        try {
            return ((ClanTabs) plugin.clanTabs()).view(p, clan);
        } catch (Throwable t) {
            return false;
        }
    }

    /** MiniMessage / placeholder value -> legacy & text for GenCore. */
    public static String legacy(Object value) {
        if (value instanceof com.dex.genclans.text.Text.Mini m) {
            return LegacyComponentSerializer.legacyAmpersand().serialize(com.dex.genclans.text.Text.MM.deserialize(m.value()));
        }
        return value == null ? "" : String.valueOf(value);
    }
}
