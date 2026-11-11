package com.dex.genclans.hook;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.RegisteredServiceProvider;

/**
 * Vault money (GenClans 0.1.0: buying member slots). Only created when Vault is installed, so its classes are never
 * loaded without it.
 */
public final class VaultEconomy {

    private final Economy economy;

    private VaultEconomy(Economy economy) {
        this.economy = economy;
    }

    /** {@code null} when no economy plugin is registered with Vault. */
    public static VaultEconomy create() {
        RegisteredServiceProvider<Economy> rsp = Bukkit.getServicesManager().getRegistration(Economy.class);
        return rsp == null || rsp.getProvider() == null ? null : new VaultEconomy(rsp.getProvider());
    }

    public double balance(OfflinePlayer player) {
        return economy.getBalance(player);
    }

    /** Takes {@code amount}; false (nothing taken) when the player has less. */
    public boolean withdraw(OfflinePlayer player, double amount) {
        if (amount <= 0) return true;
        if (!economy.has(player, amount)) return false;
        return economy.withdrawPlayer(player, amount).transactionSuccess();
    }
}
