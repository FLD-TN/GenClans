package com.dex.genclans.command;

import com.dex.genclans.GenClansPlugin;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;

/** {@code /ac <tin nhắn>}: chat with the clan and every allied clan (GenClans 0.1.0). */
public final class AllyChatCommand implements TabExecutor {

    private final GenClansPlugin plugin;

    public AllyChatCommand(GenClansPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            plugin.messages().send(sender, "player-only");
            return true;
        }
        if (args.length == 0) {
            plugin.messages().send(p, "usage", "usage", "/" + label + " <tin nhắn>");
            return true;
        }
        plugin.genActions().allyChat(p, String.join(" ", args));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return List.of();
    }
}
