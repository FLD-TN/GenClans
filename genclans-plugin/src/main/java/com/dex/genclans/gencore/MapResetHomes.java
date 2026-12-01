package com.dex.genclans.gencore;

import com.dex.gencore.api.event.MapResetEvent;
import com.dex.genclans.GenClansPlugin;
import com.dex.genclans.clan.ClanData;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

/**
 * Owner 01/12/2026: when GenCore wipes the base map, clan homes ({@code /clan sethome}) in the base world point at
 * the old map: they are removed. Homes in other worlds stay. Only registered while GenCore is enabled.
 */
public final class MapResetHomes implements Listener {

    private final GenClansPlugin plugin;

    public MapResetHomes(GenClansPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onReset(MapResetEvent event) {
        String world = event.world() == null ? "" : event.world();
        int removed = 0;
        for (ClanData clan : plugin.manager().clans()) {
            String home = clan.home();
            if (home.isEmpty()) continue;
            String homeWorld = home.split(";", 2)[0];
            if (!world.isEmpty() && !homeWorld.equalsIgnoreCase(world)) continue;
            clan.home("");
            plugin.database().saveClan(clan);
            removed++;
        }
        if (removed > 0) plugin.getLogger().info("Map reset: removed " + removed + " clan home(s) in " + world);
    }
}
