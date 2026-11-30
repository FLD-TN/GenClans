package com.dex.genclans.gencore;

import com.dex.genclans.GenClansPlugin;
import com.dex.genclans.clan.ClanData;
import com.dex.genclans.command.ClanHome;
import com.dex.genclans.util.Names;
import com.dex.gencore.api.GenMenuApi;
import com.dex.gencore.util.BlockPos;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Owner 30/11/2026: a new player does not know /clan sethome, dies or wanders off and cannot find his base again.
 * A clan with a Lõi Cube but no usable home (none set, or the old one is no longer in a cube of the clan) gets one
 * on its own: the most open spot of the cube of its oldest core. /clan home works right after the first core;
 * /clan sethome still moves it. Checked every few seconds for the clans of online players (placing a core goes
 * through a confirm box, so the place event alone is not enough).
 */
public final class AutoHome {

    private AutoHome() {
    }

    public static void check(GenClansPlugin plugin) {
        Set<ClanData> seen = new HashSet<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            ClanData clan = plugin.manager().of(p.getUniqueId());
            if (clan == null || !seen.add(clan)) continue;
            Location home = ClanHome.decode(clan.home());
            if (home != null && clan.uuid().equals(HomeRules.cubeOwner(home))) continue;
            List<BlockPos> cores = GenMenuApi.clanCores(clan.uuid());
            if (cores.isEmpty()) continue;
            BlockPos core = cores.get(0);
            World w = Bukkit.getWorld(core.world());
            if (w == null || !w.isChunkLoaded(core.x() >> 4, core.z() >> 4)) continue;
            Location spot = CubeTeleport.safeSpot(w, core.cube());
            if (spot == null || !clan.uuid().equals(HomeRules.cubeOwner(spot))) continue;
            clan.home(ClanHome.encode(spot));
            plugin.database().saveClan(clan);
            plugin.messages().send(Names.online(clan), "home-auto-set",
                    "x", spot.getBlockX(), "y", spot.getBlockY(), "z", spot.getBlockZ());
        }
    }
}
