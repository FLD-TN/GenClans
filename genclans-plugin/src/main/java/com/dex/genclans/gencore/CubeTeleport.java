package com.dex.genclans.gencore;

import com.dex.genclans.GenClansPlugin;
import com.dex.genclans.clan.ClanData;
import com.dex.gencore.api.GenMenuApi;
import com.dex.gencore.util.BlockPos;
import com.dex.gencore.util.CubePos;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * The Minh Chủ goes to one of the clan's cubes (owner 23/11/2026). Cubes are often walled in for defence, so the
 * spot is the most open place inside the cube's own 16x16 (two free blocks to stand in, solid safe ground, the most
 * free blocks around); a cube with no room inside gives the top of its 16x16 column instead.
 */
final class CubeTeleport {

    private static final Set<Material> HAZARDS = EnumSet.noneOf(Material.class);

    static {
        for (String n : List.of("LAVA", "FIRE", "SOUL_FIRE", "MAGMA_BLOCK", "CACTUS", "CAMPFIRE", "SOUL_CAMPFIRE",
                "SWEET_BERRY_BUSH", "POWDER_SNOW", "POINTED_DRIPSTONE", "WITHER_ROSE", "COBWEB", "WATER",
                "BUBBLE_COLUMN")) {
            Material m = Material.matchMaterial(n);
            if (m != null) HAZARDS.add(m);
        }
    }

    private CubeTeleport() {
    }

    /** Warmup like /clan home, then the safe spot of the cube (checked again when it is time to go). */
    static void start(GenClansPlugin plugin, Player p, ClanData clan, BlockPos core, int n) {
        if (GenMenuApi.inCombat(p)) {
            plugin.messages().send(p, "cube-in-combat");
            plugin.sounds().play(p, "error");
            return;
        }
        plugin.clanHome().warmup(p, "cube-warmup", "cube-cancelled", () -> go(plugin, p, clan, core, n), "n", n);
    }

    private static void go(GenClansPlugin plugin, Player p, ClanData clan, BlockPos core, int n) {
        World w = Bukkit.getWorld(core.world());
        if (!p.isOnline()) return;
        if (!p.getUniqueId().equals(clan.leader()) || plugin.manager().of(p.getUniqueId()) != clan) {
            plugin.messages().send(p, "cube-not-leader");
            return;
        }
        if (w == null || !clan.uuid().equals(GenMenuApi.cubeOwner(new Location(w, core.x(), core.y(), core.z())))) {
            plugin.messages().send(p, "cube-lost");
            plugin.sounds().play(p, "error");
            return;
        }
        CubePos cube = core.cube();
        // the cube may cross chunk borders (map grid offset): every chunk it touches is loaded first
        List<CompletableFuture<?>> loads = new ArrayList<>();
        for (int cx = cube.minX() >> 4; cx <= (cube.minX() + 15) >> 4; cx++) {
            for (int cz = cube.minZ() >> 4; cz <= (cube.minZ() + 15) >> 4; cz++) loads.add(w.getChunkAtAsync(cx, cz));
        }
        CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new)).thenRun(() -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline()) return;
            Location spot = safeSpot(w, cube);
            if (spot == null) {
                plugin.messages().send(p, "cube-no-spot");
                plugin.sounds().play(p, "error");
                return;
            }
            p.teleport(spot);
            plugin.messages().send(p, "cube-teleported", "n", n, "x", spot.getBlockX(), "y", spot.getBlockY(),
                    "z", spot.getBlockZ());
            plugin.sounds().play(p, "success");
        }));
    }

    /** Most open place to stand inside the cube, else the top of its 16x16 column, null when neither. */
    static Location safeSpot(World w, CubePos c) {
        int x0 = c.minX();
        int y0 = c.minY();
        int z0 = c.minZ();
        int[] best = null;
        int bestScore = -1;
        double bestDist = 0;
        for (int y = y0; y < y0 + 16; y++) {
            for (int x = x0; x < x0 + 16; x++) {
                for (int z = z0; z < z0 + 16; z++) {
                    if (!standable(w, x, y, z)) continue;
                    int score = openness(w, x, y, z);
                    double d = dist(x - x0, z - z0);
                    if (score > bestScore || (score == bestScore && d < bestDist)) {
                        best = new int[] {x, y, z};
                        bestScore = score;
                        bestDist = d;
                    }
                }
            }
        }
        if (best == null) {
            for (int x = x0; x < x0 + 16; x++) {
                for (int z = z0; z < z0 + 16; z++) {
                    int y = w.getHighestBlockYAt(x, z) + 1;
                    if (!standable(w, x, y, z)) continue;
                    double d = dist(x - x0, z - z0);
                    if (best == null || d < bestDist) {
                        best = new int[] {x, y, z};
                        bestDist = d;
                    }
                }
            }
        }
        if (best == null) return null;
        Location l = new Location(w, best[0] + 0.5, best[1], best[2] + 0.5);
        // face the middle of the cube
        l.setDirection(new org.bukkit.util.Vector(x0 + 8 - l.getX(), 0, z0 + 8 - l.getZ()).normalize().multiply(1));
        if (!Double.isFinite(l.getYaw())) l.setYaw(0);
        l.setPitch(0);
        return l;
    }

    private static double dist(int dx, int dz) {
        return (dx - 7.5) * (dx - 7.5) + (dz - 7.5) * (dz - 7.5);
    }

    private static boolean free(Block b) {
        return b.isPassable() && !b.isLiquid() && !HAZARDS.contains(b.getType());
    }

    private static boolean standable(World w, int x, int y, int z) {
        if (y - 1 < w.getMinHeight() || y + 1 >= w.getMaxHeight()) return false;
        Block ground = w.getBlockAt(x, y - 1, z);
        return free(w.getBlockAt(x, y, z)) && free(w.getBlockAt(x, y + 1, z))
                && ground.getType().isSolid() && !HAZARDS.contains(ground.getType());
    }

    /** Free blocks around the two standing blocks (0-16), +4 with room above the head. */
    private static int openness(World w, int x, int y, int z) {
        int n = 0;
        for (int dy = 0; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if ((dx != 0 || dz != 0) && free(w.getBlockAt(x + dx, y + dy, z + dz))) n++;
                }
            }
        }
        if (y + 2 < w.getMaxHeight() && free(w.getBlockAt(x, y + 2, z))) n += 4;
        return n;
    }
}
