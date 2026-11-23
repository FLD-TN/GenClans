package com.dex.genclans.gui;

import com.dex.genclans.GenClansPlugin;
import com.dex.genclans.clan.ClanData;
import com.dex.genclans.clan.ClanSnapshot;
import com.dex.genclans.clan.Managers;
import com.dex.genclans.util.Durations;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * {@code menus/clan-allies.yml} (GenClans 0.1.0): the clan's allies, or the alliance requests waiting for an answer.
 * With MANAGE_ALLIES: shift + right click an ally ends the alliance, left / right click a request accepts / denies.
 */
public final class AllyMenu extends PagedMenu {

    private boolean requests;

    public AllyMenu(GenClansPlugin plugin, Player viewer) {
        super(plugin, viewer, "clan-allies");
    }

    private ClanData clan() {
        return plugin.manager().of(viewer.getUniqueId());
    }

    @Override
    public void open() {
        if (clan() == null) {
            plugin.guis().openList(viewer);
            return;
        }
        super.open();
    }

    @Override
    protected Object[] titlePlaceholders() {
        ClanData clan = clan();
        return new Object[]{"view", text(requests ? "view-requests" : "view-allies"),
                "clan", clan == null ? "" : clan.name().placeholder()};
    }

    @Override
    protected void draw() {
        ClanData clan = clan();
        if (clan == null) return;
        // everyone sees the menu; MANAGE_ALLIES (the Minh Chủ always) answers requests and ends alliances
        boolean manages = plugin.manager().can(clan, viewer.getUniqueId(), com.dex.genclans.clan.RolePermission.MANAGE_ALLIES);
        fillEmpty();
        List<UUID> ids = requests ? plugin.allies().incoming(clan.uuid()) : new ArrayList<>(clan.allies());
        List<ClanSnapshot> shown = new ArrayList<>();
        for (UUID id : ids) {
            ClanSnapshot s = plugin.index().get(id);
            if (s != null) shown.add(s);
        }
        List<Integer> slots = content();
        List<ClanSnapshot> visible = pageOf(shown);
        for (int i = 0; i < visible.size() && i < slots.size(); i++) {
            ClanSnapshot other = visible.get(i);
            set(slots.get(i), item(clan, other, manages), click -> clicked(other, click, manages));
        }
        paging('P', 'N', shown.size());
        placeStatic('I', null, "count", clan.allies().size(), "max", plugin.genSettings().allyMax(),
                "requests", plugin.allies().incoming(clan.uuid()).size());
        placeStatic('F', click -> {
            requests = !requests;
            page = 0;
            open();
        }, "view", text(requests ? "view-allies" : "view-requests"));
        placeStatic('A', click -> {
            viewer.closeInventory();
            plugin.messages().send(viewer, "ally-how-to", "max", plugin.genSettings().allyMax());
        });
        placeStatic('B', click -> plugin.guis().openMain(viewer));
    }

    private ItemStack item(ClanData own, ClanSnapshot other, boolean manages) {
        Object[] ph = clanPlaceholders(other);
        if (requests) {
            long left = plugin.allies().secondsLeft(own.uuid(), other.uuid());
            ph = join(ph, new Object[]{"expiry", Durations.format(left, plugin.messages())});
            ItemStack item = clanIcon(other, "request-item", ph);
            if (manages) ClanMenu.appendLore(item, section("request-item").getStringList("lore-manage"), ph);
            return item;
        }
        ItemStack item = clanIcon(other, "ally-item", ph);
        if (manages) ClanMenu.appendLore(item, section("ally-item").getStringList("lore-manage"), ph);
        return item;
    }

    private void clicked(ClanSnapshot other, ClickType click, boolean manages) {
        if (!manages) return;
        if (requests) {
            if (click == ClickType.LEFT) plugin.genActions().accept(viewer, other.key());
            else if (click == ClickType.RIGHT) plugin.genActions().deny(viewer, other.key());
            else return;
            refresh();
            return;
        }
        if (click == ClickType.SHIFT_RIGHT) plugin.genActions().remove(viewer, other.key());
    }
}
