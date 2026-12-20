package com.dex.genclans.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/**
 * GenPvP settings of {@code config.yml} (GenClans 0.1.0): alliances and member slots. Every key has a default in
 * code, so an older config.yml keeps working after a jar update.
 *
 * @param allyMax            allied clans per clan
 * @param allyRequestSeconds how long an alliance request waits for an answer
 * @param allyPvp            whether members of allied clans may damage each other
 * @param allyChatShortcut   chat prefix that sends to the alliance chat ("" = off)
 * @param slotPrices         member slots -> price in Vault money to reach that number (e.g. 4 -> 100M)
 * @param homeWarmup         seconds standing still before {@code /clan home} teleports (0 = at once)
 * @param homeCooldown       seconds between two {@code /clan home} of a player
 * @param homeOwnCube        with GenCore: the home must be in a cube of the clan (set and use)
 */
public record GenSettings(int allyMax, int allyRequestSeconds, boolean allyPvp, String allyChatShortcut,
                          String allyChatFormat, Map<Integer, Double> slotPrices, int vaultRows,
                          String vaultTitle, int homeWarmup, int homeCooldown, boolean homeOwnCube) {

    /**
     * {@code ally.enabled} (owner 30/11/2026: closed; reopened 20/12/2026 with max 1 ally, see {@link #alliesFriendly}): false = no ally commands, menus, chat or
     * messages, and alliances already formed count for nothing (kept in the database for when they open again).
     * Static so the API and listeners read it without the settings object.
     */
    private static volatile boolean alliesOpen = true;

    /**
     * {@code ally.friendly} (owner 20/12/2026: false): false = an alliance is only the ally chat, the ally menu and the
     * list; allied clans still fight, raid each other and stay apart in every event (bombs, turrets, totems, pets,
     * outposts...). The API ({@code isAlly}, {@code isFriendly}, {@code relation}) then reports them as outsiders, so
     * every GenPvP plugin treats them so. true = allies count as friends there (the old behaviour).
     */
    private static volatile boolean alliesFriendly = false;

    /** Tests: forces {@link #alliesFriendly()} whatever config.yml says ({@code null} = config.yml). */
    private static volatile Boolean forcedFriendly;

    public static boolean alliesFriendly() {
        Boolean f = forcedFriendly;
        return alliesOpen() && (f != null ? f : alliesFriendly);
    }

    public static void forceAlliesFriendly(Boolean friendly) {
        forcedFriendly = friendly;
    }

    /** {@code vault.enabled} (owner 01/12/2026: clan vault closed): false = no /clan kho, no vault button. */
    private static volatile boolean vaultOpen = false;

    public static boolean vaultOpen() {
        return vaultOpen;
    }

    /** Tests: forces alliances open / closed whatever config.yml says ({@code null} = config.yml). */
    private static volatile Boolean forcedOpen;

    public static boolean alliesOpen() {
        Boolean f = forcedOpen;
        return f != null ? f : alliesOpen;
    }

    public static void forceAlliesOpen(Boolean open) {
        forcedOpen = open;
    }

    static final String DEFAULT_ALLY_SPY_FORMAT =
            "&#FF5555Giám sát &7| &#4DA6FF[Đồng minh] &8[%clan%&8] &#A8D8FF%player%&8: &#DDEEFF%message%";
    /** {@code ally.spy-format}: the ally chat as staff with {@code /clanadmin spy} on see it (owner 20/12/2026). */
    private static volatile String allySpyFormat = DEFAULT_ALLY_SPY_FORMAT;

    public static String allySpyFormat() {
        return allySpyFormat;
    }

    public static GenSettings from(YamlConfiguration y) {
        allySpyFormat = YamlFiles.string(y, "ally.spy-format", DEFAULT_ALLY_SPY_FORMAT);
        alliesOpen = YamlFiles.bool(y, "ally.enabled", true);
        alliesFriendly = YamlFiles.bool(y, "ally.friendly", false);
        vaultOpen = YamlFiles.bool(y, "vault.enabled", false);
        int max = (int) Math.max(0, YamlFiles.integer(y, "ally.max", 1));
        int request = (int) Math.max(10, YamlFiles.integer(y, "ally.request-seconds", 300));
        boolean pvp = YamlFiles.bool(y, "ally.pvp", false);
        String shortcut = YamlFiles.string(y, "ally.chat-shortcut", "@");
        String format = YamlFiles.string(y, "ally.chat-format",
                "&#4DA6FF[Đồng minh] &8[%clan%&8] &#A8D8FF%player%&8: &#DDEEFF%message%");
        Map<Integer, Double> prices = new TreeMap<>();
        // the server's file first, else the bundled defaults (getConfigurationSection alone would return an empty
        // section created from the defaults, without their keys)
        String path = "member-slots.prices";
        ConfigurationSection s = y.contains(path, true) ? y.getConfigurationSection(path)
                : y.getDefaults() == null ? null : y.getDefaults().getConfigurationSection(path);
        if (s == null) {
            prices.put(4, 100_000_000d);
            prices.put(5, 100_000_000_000d);
        } else {
            for (String key : s.getKeys(false)) {
                try {
                    int slots = Integer.parseInt(key.trim());
                    // get(key) also reads the bundled defaults; getDouble(key, def) would not
                    Object value = s.get(key);
                    double price = value instanceof Number n ? n.doubleValue() : -1;
                    if (slots > 0 && price >= 0) prices.put(slots, price);
                } catch (NumberFormatException ignored) {
                    // not a number: skipped
                }
            }
        }
        return new GenSettings(max, request, pvp, shortcut, format, Collections.unmodifiableMap(prices),
                (int) YamlFiles.integer(y, "vault.rows", 6), YamlFiles.string(y, "vault.title", "Kho bang | %clan%"),
                (int) Math.max(0, YamlFiles.integer(y, "home.warmup-seconds", 3)),
                (int) Math.max(0, YamlFiles.integer(y, "home.cooldown-seconds", 10)),
                YamlFiles.bool(y, "home.require-own-cube", true));
    }

    /** The highest number of slots that can be bought, or {@code current} when nothing is for sale. */
    public int maxSlots(int current) {
        int max = current;
        for (int slots : slotPrices.keySet()) max = Math.max(max, slots);
        return max;
    }

    /** Price of the next slot after {@code current}, {@code -1} when the clan is already at the top. */
    public double nextSlotPrice(int current) {
        Double price = slotPrices.get(current + 1);
        return price == null ? -1 : price;
    }
}
