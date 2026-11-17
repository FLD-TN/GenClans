package com.dex.genclans.gencore;

import com.dex.gencore.api.GenMenuApi;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.UUID;

/** GenCore's view of a clan home (cube owner, combat); only called while GenCore is enabled. */
public final class HomeRules {

    private HomeRules() {
    }

    /** The clan that owns the cube at the location, {@code null} when nobody does. */
    public static UUID cubeOwner(Location at) {
        return GenMenuApi.cubeOwner(at);
    }

    public static boolean inCombat(Player p) {
        return GenMenuApi.inCombat(p);
    }
}
