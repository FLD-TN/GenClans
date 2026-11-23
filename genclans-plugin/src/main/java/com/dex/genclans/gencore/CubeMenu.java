package com.dex.genclans.gencore;

import com.dex.genclans.GenClansPlugin;
import com.dex.genclans.clan.ClanData;
import com.dex.genclans.gui.MenuItems;
import com.dex.genclans.gui.PagedMenu;
import com.dex.gencore.api.GenMenuApi;
import com.dex.gencore.util.BlockPos;
import com.dex.gencore.util.CubePos;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * {@code menus/clan-cubes.yml} (owner 23/11/2026): the Minh Chủ's list of the clan's cubes, opened with a right click
 * on Lõi cube bang hội in /clan. Each cube shows where it is; a left click teleports to an open spot inside it.
 */
final class CubeMenu extends PagedMenu {

    private List<BlockPos> cores = List.of();

    CubeMenu(GenClansPlugin plugin, Player viewer) {
        super(plugin, viewer, "clan-cubes");
    }

    private ClanData clan() {
        return plugin.manager().of(viewer.getUniqueId());
    }

    @Override
    public void open() {
        ClanData c = clan();
        if (c == null || !viewer.getUniqueId().equals(c.leader())) {
            plugin.messages().send(viewer, "cube-not-leader");
            plugin.sounds().play(viewer, "error");
            return;
        }
        cores = GenMenuApi.clanCores(c.uuid());
        super.open();
    }

    @Override
    protected Object[] titlePlaceholders() {
        return new Object[] {"count", cores.size()};
    }

    @Override
    protected void draw() {
        ClanData c = clan();
        if (c == null) return;
        cores = GenMenuApi.clanCores(c.uuid());
        fillEmpty();
        List<Integer> slots = content();
        List<BlockPos> visible = pageOf(cores);
        int first = page * Math.max(1, slots.size());
        for (int i = 0; i < visible.size() && i < slots.size(); i++) {
            BlockPos core = visible.get(i);
            int n = first + i + 1;
            CubePos cube = core.cube();
            ItemStack item = MenuItems.build(section("cube-item"), "n", n, "x", core.x(), "y", core.y(), "z", core.z(),
                    "min_x", cube.minX(), "min_y", cube.minY(), "min_z", cube.minZ(),
                    "max_x", cube.minX() + 15, "max_y", cube.minY() + 15, "max_z", cube.minZ() + 15);
            if (item == null) continue;
            set(slots.get(i), item, click -> {
                if (click != ClickType.LEFT) return;
                viewer.closeInventory();
                CubeTeleport.start(plugin, viewer, c, core, n);
            });
        }
        paging('P', 'N', cores.size());
        placeStatic('I', null, "count", cores.size());
        placeStatic('B', click -> plugin.guis().openMain(viewer));
    }
}
