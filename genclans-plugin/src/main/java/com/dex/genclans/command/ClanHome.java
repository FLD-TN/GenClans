package com.dex.genclans.command;

import com.dex.genclans.GenClansPlugin;
import com.dex.genclans.clan.ClanData;
import com.dex.genclans.clan.Managers;
import com.dex.genclans.util.Names;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Clan home (replaces GenCore's team respawn beacon): Minh Chủ / Phó Bang set it with {@code /clan sethome}, every
 * member goes there with {@code /clan home} after standing still {@code home.warmup-seconds}. With GenCore the home
 * must lie in a cube of the clan, and no one in combat may use it.
 */
public final class ClanHome {

    private final GenClansPlugin plugin;
    private final Map<UUID, BukkitTask> pending = new HashMap<>();
    private final Map<UUID, Long> lastUse = new HashMap<>();

    public ClanHome(GenClansPlugin plugin) {
        this.plugin = plugin;
    }

    private void send(Player p, String key, Object... ph) {
        plugin.messages().send(p, key, ph);
    }

    private void fail(Player p, String key, Object... ph) {
        send(p, key, ph);
        plugin.sounds().play(p, "error");
    }

    private boolean genCore() {
        return Bukkit.getPluginManager().isPluginEnabled("GenCore");
    }

    /** With GenCore and {@code require-own-cube}: whether the location is in a cube of the clan. */
    private boolean inOwnCube(Location at, ClanData clan) {
        if (!genCore() || !plugin.genSettings().homeOwnCube()) return true;
        return clan.uuid().equals(com.dex.genclans.gencore.HomeRules.cubeOwner(at));
    }

    private boolean inCombat(Player p) {
        return genCore() && com.dex.genclans.gencore.HomeRules.inCombat(p);
    }

    public void set(Player p) {
        ClanData clan = plugin.manager().of(p.getUniqueId());
        if (clan == null) {
            fail(p, "error-not-in-clan");
            return;
        }
        if (!plugin.manager().can(clan, p.getUniqueId(), com.dex.genclans.clan.RolePermission.SET_HOME)) {
            fail(p, "home-no-permission");
            return;
        }
        Location at = p.getLocation();
        if (!inOwnCube(at, clan)) {
            fail(p, "home-not-own-cube");
            return;
        }
        clan.home(encode(at));
        plugin.database().saveClan(clan);
        plugin.messages().send(Names.online(clan), "home-set", "player", p.getName(),
                "x", at.getBlockX(), "y", at.getBlockY(), "z", at.getBlockZ());
        plugin.sounds().play(p, "success");
    }

    public void delete(Player p) {
        ClanData clan = plugin.manager().of(p.getUniqueId());
        if (clan == null) {
            fail(p, "error-not-in-clan");
            return;
        }
        if (!plugin.manager().can(clan, p.getUniqueId(), com.dex.genclans.clan.RolePermission.SET_HOME)) {
            fail(p, "home-no-permission");
            return;
        }
        if (clan.home().isEmpty()) {
            fail(p, "home-none");
            return;
        }
        clan.home("");
        plugin.database().saveClan(clan);
        plugin.messages().send(Names.online(clan), "home-deleted", "player", p.getName());
    }

    public void teleport(Player p) {
        ClanData clan = plugin.manager().of(p.getUniqueId());
        if (clan == null) {
            fail(p, "error-not-in-clan");
            return;
        }
        if (!plugin.manager().can(clan, p.getUniqueId(), com.dex.genclans.clan.RolePermission.USE_HOME)) {
            fail(p, "home-no-use-permission");
            return;
        }
        Location home = decode(clan.home());
        if (home == null) {
            fail(p, "home-none");
            return;
        }
        if (!inOwnCube(home, clan)) {
            fail(p, "home-invalid");
            return;
        }
        if (inCombat(p)) {
            fail(p, "home-in-combat");
            return;
        }
        long now = System.currentTimeMillis();
        long wait = lastUse.getOrDefault(p.getUniqueId(), 0L) + plugin.genSettings().homeCooldown() * 1000L - now;
        if (wait > 0) {
            fail(p, "home-cooldown", "seconds", (wait + 999) / 1000);
            return;
        }
        warmup(p, "home-warmup", "home-cancelled", () -> go(p, clan));
    }

    /**
     * Stand still {@code home.warmup-seconds} (moving, being hit or getting into combat cancels), then {@code then}
     * runs. Shared by /clan home and the cube teleport of the Minh Chủ. {@code ph} go to the warmup message.
     */
    public void warmup(Player p, String warmupKey, String cancelledKey, Runnable then, Object... ph) {
        cancel(p.getUniqueId());
        int warmup = plugin.genSettings().homeWarmup();
        if (warmup <= 0) {
            then.run();
            return;
        }
        Object[] all = new Object[ph.length + 2];
        all[0] = "seconds";
        all[1] = warmup;
        System.arraycopy(ph, 0, all, 2, ph.length);
        send(p, warmupKey, all);
        Location start = p.getLocation().clone();
        double health = p.getHealth();
        int[] left = {warmup * 2};
        pending.put(p.getUniqueId(), Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!p.isOnline()) {
                cancel(p.getUniqueId());
                return;
            }
            Location l = p.getLocation();
            boolean moved = l.getWorld() != start.getWorld() || l.distanceSquared(start) > 0.36;
            if (moved || p.getHealth() < health || inCombat(p)) {
                cancel(p.getUniqueId());
                fail(p, cancelledKey);
                return;
            }
            if (--left[0] <= 0) {
                cancel(p.getUniqueId());
                then.run();
            }
        }, 10L, 10L));
    }

    private void go(Player p, ClanData clan) {
        Location home = decode(clan.home());
        if (home == null || !inOwnCube(home, clan)) {
            fail(p, home == null ? "home-none" : "home-invalid");
            return;
        }
        lastUse.put(p.getUniqueId(), System.currentTimeMillis());
        p.teleport(home);
        send(p, "home-teleported");
        plugin.sounds().play(p, "success");
    }

    public void cancel(UUID player) {
        BukkitTask t = pending.remove(player);
        if (t != null) t.cancel();
    }

    public void shutdown() {
        for (BukkitTask t : pending.values()) t.cancel();
        pending.clear();
    }

    public static String encode(Location l) {
        return l.getWorld().getName() + ";" + fmt(l.getX()) + ";" + fmt(l.getY()) + ";" + fmt(l.getZ()) + ";"
                + fmt(l.getYaw()) + ";" + fmt(l.getPitch());
    }

    private static String fmt(double d) {
        return String.format(Locale.ROOT, "%.2f", d);
    }

    /** The stored home, {@code null} when none or its world is not loaded. */
    public static Location decode(String s) {
        if (s == null || s.isBlank()) return null;
        String[] a = s.split(";");
        if (a.length < 4) return null;
        World w = Bukkit.getWorld(a[0]);
        if (w == null) return null;
        try {
            return new Location(w, Double.parseDouble(a[1]), Double.parseDouble(a[2]), Double.parseDouble(a[3]),
                    a.length > 4 ? Float.parseFloat(a[4]) : 0f, a.length > 5 ? Float.parseFloat(a[5]) : 0f);
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
