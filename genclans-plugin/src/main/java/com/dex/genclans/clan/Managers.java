package com.dex.genclans.clan;

import com.dex.genclans.api.ClanRole;

import java.util.UUID;

/** Who runs a clan: the Minh Chủ and the Phó Bang (icons, allies, member slots). */
public final class Managers {

    private Managers() {
    }

    public static boolean manages(ClanData clan, UUID player) {
        if (clan == null) return false;
        ClanRole role = clan.roleOf(player);
        return role == ClanRole.LEADER || role == ClanRole.VICE;
    }
}
