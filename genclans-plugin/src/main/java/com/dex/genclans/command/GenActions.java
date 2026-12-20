package com.dex.genclans.command;

import com.dex.genclans.GenClansPlugin;
import com.dex.genclans.api.ClanRole;
import com.dex.genclans.chat.ClanChat;
import com.dex.genclans.clan.AllyService;
import com.dex.genclans.clan.ClanData;
import com.dex.genclans.clan.Managers;
import com.dex.genclans.config.RoleRegistry;
import com.dex.genclans.gui.ConfirmMenu;
import com.dex.genclans.hook.VaultEconomy;
import com.dex.genclans.util.Names;
import com.dex.genclans.util.Numbers;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** GenPvP actions of GenClans 0.1.0: alliances, alliance chat and member slots. */
public final class GenActions {

    private final GenClansPlugin plugin;

    public GenActions(GenClansPlugin plugin) {
        this.plugin = plugin;
    }

    private AllyService allies() {
        return plugin.allies();
    }

    private void send(Player p, String key, Object... ph) {
        plugin.messages().send(p, key, ph);
    }

    /** Online members who may manage the alliances of a clan (MANAGE_ALLIES; the Minh Chủ always). */
    private List<Player> managers(ClanData clan) {
        List<Player> out = new ArrayList<>();
        for (Player p : Names.online(clan)) {
            if (plugin.manager().can(clan, p.getUniqueId(), com.dex.genclans.clan.RolePermission.MANAGE_ALLIES)) out.add(p);
        }
        return out;
    }

    private void toClan(ClanData clan, String key, Object... ph) {
        plugin.messages().send(Names.online(clan), key, ph);
    }

    /** {@code /clan ally <mã>}, also the name typed with colours removed. */
    public ClanData findClan(String key) {
        if (key == null || key.isBlank()) return null;
        return plugin.manager().byKey(key.trim());
    }

    private boolean failed(Player p, AllyService.Result r, ClanData other) {
        if (r == AllyService.Result.OK) return false;
        Object[] ph = {"clan", other == null ? "" : other.name().placeholder(),
                "max", plugin.genSettings().allyMax()};
        switch (r) {
            case NOT_IN_CLAN -> send(p, "error-not-in-clan");
            case NO_PERMISSION -> send(p, "ally-error-no-permission");
            case UNKNOWN_CLAN -> send(p, "ally-error-unknown-clan");
            case SAME_CLAN -> send(p, "ally-error-same-clan");
            case ALREADY_ALLY -> send(p, "ally-error-already", ph);
            case SELF_FULL -> send(p, "ally-error-self-full", ph);
            case TARGET_FULL -> send(p, "ally-error-target-full", ph);
            case ALREADY_REQUESTED -> send(p, "ally-error-already-requested", ph);
            case NO_REQUEST -> send(p, "ally-error-no-request", ph);
            case NOT_ALLY -> send(p, "ally-error-not-ally", ph);
            default -> {
                return false;
            }
        }
        plugin.sounds().play(p, "error");
        return true;
    }

    public void request(Player p, String key) {
        ClanData target = findClan(key);
        ClanData own = plugin.manager().of(p.getUniqueId());
        AllyService.Result r = allies().request(p.getUniqueId(), target);
        if (r == AllyService.Result.ACCEPTED_THEIRS) {
            announceFormed(own, target);
            return;
        }
        if (failed(p, r, target)) return;
        long seconds = plugin.genSettings().allyRequestSeconds();
        send(p, "ally-request-sent", "clan", target.name().placeholder());
        plugin.messages().send(managers(target), "ally-request-received", "clan", own.name().placeholder(),
                "key", own.key(), "expiry", com.dex.genclans.util.Durations.format(seconds, plugin.messages()));
    }

    /** {@code key} may be null when exactly one clan is asking. */
    public void accept(Player p, String key) {
        ClanData own = plugin.manager().of(p.getUniqueId());
        ClanData from = key == null ? onlyRequest(own) : findClan(key);
        if (failed(p, allies().accept(p.getUniqueId(), from), from)) return;
        announceFormed(own, from);
    }

    private ClanData onlyRequest(ClanData own) {
        if (own == null) return null;
        List<UUID> in = allies().incoming(own.uuid());
        return in.size() == 1 ? plugin.manager().clan(in.get(0)) : null;
    }

    private void announceFormed(ClanData a, ClanData b) {
        toClan(a, "ally-formed", "clan", b.name().placeholder());
        toClan(b, "ally-formed", "clan", a.name().placeholder());
    }

    public void deny(Player p, String key) {
        ClanData own = plugin.manager().of(p.getUniqueId());
        ClanData from = key == null ? onlyRequest(own) : findClan(key);
        if (failed(p, allies().deny(p.getUniqueId(), from), from)) return;
        send(p, "ally-denied", "clan", from.name().placeholder());
        plugin.messages().send(managers(from), "ally-denied-notify", "clan", own.name().placeholder());
    }

    /** Asks for confirmation, then ends the alliance. */
    public void remove(Player p, String key) {
        ClanData own = plugin.manager().of(p.getUniqueId());
        ClanData other = findClan(key);
        if (own == null) {
            send(p, "error-not-in-clan");
            return;
        }
        if (!plugin.manager().can(own, p.getUniqueId(), com.dex.genclans.clan.RolePermission.MANAGE_ALLIES)) {
            failed(p, AllyService.Result.NO_PERMISSION, other);
            return;
        }
        if (other == null) {
            failed(p, AllyService.Result.UNKNOWN_CLAN, null);
            return;
        }
        if (!own.allies().contains(other.uuid())) {
            failed(p, AllyService.Result.NOT_ALLY, other);
            return;
        }
        new ConfirmMenu.Request(plugin, p, "ally-remove")
                .placeholders("clan", other.name().placeholder())
                .open(() -> {
                    ClanData again = findClan(other.key());
                    if (failed(p, allies().remove(p.getUniqueId(), again), again)) return;
                    toClan(own, "ally-ended", "clan", other.name().placeholder());
                    toClan(other, "ally-ended", "clan", own.name().placeholder());
                });
    }

    /**
     * {@code /clan ally chat}: every line typed goes to the alliance chat (the clan and its allies) until it is run
     * again; clan chat mode goes off. Replaces {@code /ac} (owner 23/11/2026).
     */
    public void toggleAllyMode(Player p) {
        ClanData clan = plugin.manager().of(p.getUniqueId());
        if (clan == null) {
            send(p, "error-not-in-clan");
            return;
        }
        boolean on = !plugin.playerSettings().get(p.getUniqueId()).allyMode();
        if (on && clan.allies().isEmpty()) {
            send(p, "ally-chat-none");
            plugin.sounds().play(p, "error");
            return;
        }
        plugin.playerSettings().setAllyMode(p.getUniqueId(), on);
        send(p, on ? "ally-chat-mode-on" : "ally-chat-mode-off");
    }

    /** Alliance chat: the clan and its allies (ally chat mode). */
    public void allyChat(Player sender, String raw) {
        String message = raw == null ? "" : raw.trim();
        if (message.isEmpty()) return;
        ClanData clan = plugin.manager().of(sender.getUniqueId());
        if (clan == null) {
            send(sender, "error-not-in-clan");
            return;
        }
        if (clan.allies().isEmpty()) {
            send(sender, "ally-chat-none");
            return;
        }
        ClanRole role = clan.roleOf(sender.getUniqueId());
        RoleRegistry.RoleInfo info = plugin.roles().info(role);
        Component line = ClanChat.format(plugin.genSettings().allyChatFormat(), info, sender.getName(), message,
                clan.name().placeholder());
        List<Player> to = new ArrayList<>(Names.online(clan));
        for (UUID id : clan.allies()) {
            ClanData ally = plugin.manager().clan(id);
            if (ally != null) to.addAll(Names.online(ally));
        }
        for (Player p : to) p.sendMessage(line);
        // staff with /clanadmin spy on (genclans.spy) who are not in the chat see it too, like the clan chat
        Component spy = ClanChat.format(com.dex.genclans.config.GenSettings.allySpyFormat(), info, sender.getName(),
                message, clan.name().placeholder());
        java.util.Set<UUID> reached = new java.util.HashSet<>();
        for (Player p : to) reached.add(p.getUniqueId());
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!reached.contains(p.getUniqueId()) && plugin.playerSettings().isSpy(p.getUniqueId())
                    && p.hasPermission("genclans.spy")) {
                p.sendMessage(spy);
            }
        }
        Bukkit.getConsoleSender().sendMessage(spy);
    }

    // ------------------------------------------------------------------ member slots

    /** {@code /clan nangcap}: the Minh Chủ buys one more member slot with Vault money (asks first). */
    public void upgradeSlots(Player p) {
        upgradeSlots(p, true);
    }

    /**
     * @param ask false when the caller already showed its own confirm menu (the clan menu upgrades tab).
     *            A second confirm opened from inside a confirm's action is closed right away by that confirm,
     *            so nothing happened (owner bug 01/12/2026).
     */
    public void upgradeSlots(Player p, boolean ask) {
        ClanData clan = plugin.manager().of(p.getUniqueId());
        if (clan == null) {
            send(p, "error-not-in-clan");
            return;
        }
        if (!clan.leader().equals(p.getUniqueId())) {
            send(p, "slots-not-leader");
            plugin.sounds().play(p, "error");
            return;
        }
        int current = clan.maxMembers();
        double price = plugin.genSettings().nextSlotPrice(current);
        if (current < 0 || price < 0) {
            send(p, "slots-max", "slots", current);
            plugin.sounds().play(p, "error");
            return;
        }
        VaultEconomy eco = plugin.economy();
        if (eco == null) {
            send(p, "slots-no-economy");
            return;
        }
        String priceText = Numbers.grouped((long) price);
        Runnable buy = () -> {
            ClanData again = plugin.manager().of(p.getUniqueId());
            if (again == null || !again.uuid().equals(clan.uuid()) || again.maxMembers() != current
                    || !again.leader().equals(p.getUniqueId())) {
                send(p, "slots-changed");
                return;
            }
            if (!eco.withdraw(p, price)) {
                send(p, "slots-not-enough-money", "price", priceText,
                        "balance", Numbers.grouped((long) eco.balance(p)));
                plugin.sounds().play(p, "error");
                return;
            }
            plugin.manager().setSlots(again, current + 1, p.getUniqueId());
            toClan(again, "slots-upgraded", "player", p.getName(), "slots", current + 1, "price", priceText);
        };
        if (!ask) {
            buy.run();
            return;
        }
        new ConfirmMenu.Request(plugin, p, "member-upgrade")
                .placeholders("old", current, "new", current + 1, "price", priceText)
                .open(buy);
    }
}
