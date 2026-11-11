package com.dex.genclans.points;

import com.dex.genclans.GenClansPlugin;
import com.dex.genclans.clan.ClanData;
import com.dex.genclans.text.Text;
import com.dex.genclans.util.Names;
import org.bukkit.entity.Player;

import java.util.UUID;

/** {@link PointsService.Announcer} with {@code messages.yml}: {@code points-gained}, {@code points-lost}, {@code points-clan-cap}. */
public final class PointsAnnouncer implements PointsService.Announcer {

    private final GenClansPlugin plugin;

    public PointsAnnouncer(GenClansPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void gained(ClanData clan, UUID player, String display, long amount, long total) {
        String key = amount >= 0 ? (player == null ? "points-gained-clan" : "points-gained") : (player == null ? "points-lost-clan" : "points-lost");
        Object[] ph = {"amount", Math.abs(amount), "source", new Text.Mini(Text.legacyToMini(display)),
                "player", player == null ? "" : Names.of(player), "total", total, "clan", clan.name().placeholder()};
        for (Player p : Names.online(clan)) {
            plugin.messages().send(p, key, ph);
            if (amount > 0) plugin.sounds().play(p, "points-gained");
        }
    }

    @Override
    public void clanCapReached(ClanData clan, PointSource source, long cap) {
        plugin.actions().toClan(clan, "points-clan-cap", "cap", cap,
                "source", new Text.Mini(Text.legacyToMini(source.display())));
    }
}
