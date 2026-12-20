package com.dex.genclans;

import com.dex.genclans.api.ClanPoints;
import com.dex.genclans.api.ClanPointsImpl;
import com.dex.genclans.api.ClanService;
import com.dex.genclans.chat.ChatListener;
import com.dex.genclans.chat.ChatPrompt;
import com.dex.genclans.chat.ClanChat;
import com.dex.genclans.chat.PlayerSettingsStore;
import com.dex.genclans.chat.PromptListener;
import com.dex.genclans.command.ClanActions;
import com.dex.genclans.command.ClanAdminCommand;
import com.dex.genclans.command.ClanChatCommand;
import com.dex.genclans.command.ClanCommand;
import com.dex.genclans.command.IconCommand;
import com.dex.genclans.command.KillEventCommand;
import com.dex.genclans.command.PointsCommand;
import com.dex.genclans.listener.CombatListener;
import com.dex.genclans.listener.KillFeedback;
import com.dex.genclans.history.ClanHistory;
import com.dex.genclans.points.KillEventManager;
import com.dex.genclans.points.KillProcessor;
import com.dex.genclans.points.KillRules;
import com.dex.genclans.points.PointsAnnouncer;
import com.dex.genclans.points.PointsConfig;
import com.dex.genclans.points.PointsMigration;
import com.dex.genclans.points.PointsService;
import com.dex.genclans.gui.Guis;
import com.dex.genclans.gui.Menu;
import com.dex.genclans.gui.MenuListener;
import com.dex.genclans.api.ClanServiceImpl;
import com.dex.genclans.clan.ClanData;
import com.dex.genclans.clan.ClanIndex;
import com.dex.genclans.clan.ClanManager;
import com.dex.genclans.clan.InviteManager;
import com.dex.genclans.clan.MemberLimit;
import com.dex.genclans.clan.NoticeService;
import com.dex.genclans.config.MenuConfig;
import com.dex.genclans.config.Icons;
import com.dex.genclans.config.Messages;
import com.dex.genclans.config.Perks;
import com.dex.genclans.config.RoleRegistry;
import com.dex.genclans.config.Settings;
import com.dex.genclans.config.Sounds;
import com.dex.genclans.config.YamlFiles;
import com.dex.genclans.hook.ItemsAdderHook;
import com.dex.genclans.icon.IconGlyphs;
import com.dex.genclans.listener.SessionListener;
import com.dex.genclans.storage.Backups;
import com.dex.genclans.storage.Database;
import com.dex.genclans.text.ClanNameFormatter;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.util.List;
import java.util.logging.Level;

public final class GenClansPlugin extends JavaPlugin {

    /** data/{@code name}: written by the plugin, not edited by hand; a file of the old flat layout is moved there. */
    public java.io.File dataFile(String name) {
        java.io.File data = new java.io.File(getDataFolder(), "data");
        java.io.File now = new java.io.File(data, name);
        if (!now.exists()) {
            for (String s : new String[]{"", "-wal", "-shm", "-journal"}) {
                java.io.File old = new java.io.File(getDataFolder(), name + s);
                if (!old.isFile()) continue;
                try {
                    java.nio.file.Files.createDirectories(data.toPath());
                    java.nio.file.Files.move(old.toPath(), new java.io.File(data, name + s).toPath());
                } catch (java.io.IOException ex) {
                    getLogger().warning("Cannot move " + name + s + " to data/: " + ex.getMessage());
                }
            }
            if (!data.exists() && !data.mkdirs()) getLogger().warning("Cannot create the data folder");
        }
        return now;
    }


    private volatile Settings settings;
    private volatile Messages messages;
    private volatile Sounds sounds;
    private volatile MenuConfig menus;
    private volatile RoleRegistry roles;
    private volatile Perks perks;
    private volatile PointsConfig pointsConfig;
    private volatile Icons icons;
    private volatile com.dex.genclans.config.GenSettings genSettings;
    private com.dex.genclans.clan.AllyService allies;
    private com.dex.genclans.command.GenActions genActions;
    private com.dex.genclans.command.ClanHome clanHome;
    private com.dex.genclans.hook.VaultEconomy economy;
    private com.dex.genclans.vault.ClanVault clanVault;
    private Object clanTabs;

    /** GenCore's Team tabs ({@code com.dex.genclans.gencore.ClanTabs}), {@code null} without GenCore. */
    public Object clanTabs() {
        return clanTabs;
    }
    private final com.dex.genclans.item.ItemCodec itemCodec = com.dex.genclans.item.ItemCodec.PAPER;
    private final IconGlyphs iconGlyphs = new IconGlyphs(System::currentTimeMillis);
    private ItemsAdderHook itemsAdder;

    private Database database;
    private Backups backups;
    private final ClanIndex index = new ClanIndex();
    private ClanManager manager;
    private MemberLimit limits;
    private InviteManager invites;
    private NoticeService notices;
    private ClanServiceImpl service;
    private com.dex.genclans.vault.VaultLog vaultLog;
    private ChatPrompt prompts;
    private PlayerSettingsStore playerSettings;
    private ClanChat clanChat;
    private ClanActions actions;
    private Guis guis;
    private ClanAdminCommand adminCommand;
    private PointsService points;
    private ClanPointsImpl pointsApi;
    private KillEventManager killEvents;
    private KillProcessor kills;
    private KillFeedback killFeedback;
    private Object placeholderHook;
    private Object luckPermsHook;

    @Override
    public void onEnable() {
        if (!loadConfigs()) {
            getLogger().severe("Could not load the configuration, GenClans is disabled");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        database = Database.open(dataFile(Database.FILE), getLogger());
        if (database == null) {
            getLogger().severe("The database is unavailable, GenClans is disabled");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        // GenClans: member slots are bought (member-slots in config.yml), never read from permissions
        limits = new MemberLimit(player -> null, perks);
        invites = new InviteManager(System::currentTimeMillis, settings.inviteExpirySeconds(), settings.inviteMaxPending());
        notices = new NoticeService(this, database, this::messages);
        ClanManager.Events events = new ClanManager.Events() {
            @Override
            public <T extends Event> T call(T event) {
                Bukkit.getPluginManager().callEvent(event);
                return event;
            }
        };
        manager = new ClanManager(index, database, invites, limits, roles, settings.defaultFriendlyFire(),
                events, notices, System::currentTimeMillis, new SecureRandom());
        manager.defaultIcon(icons.defaultIcon());
        allies = new com.dex.genclans.clan.AllyService(manager, database, this::genSettings, System::currentTimeMillis,
                event -> Bukkit.getPluginManager().callEvent(event));
        manager.disbandHook(allies::forget);
        manager.history(new ClanHistory(database, System::currentTimeMillis, com.dex.genclans.util.Names::of).recorder());
        try {
            List<ClanData> loaded = database.loadClans(ClanNameFormatter::render);
            manager.load(loaded);
            getLogger().info("Loaded " + loaded.size() + " clan(s)");
            // members saved before 'last seen' existed: read once from the server's player data
            int filled = manager.backfillLastSeen(id -> Bukkit.getOfflinePlayer(id).getLastSeen());
            if (filled > 0) getLogger().info("Filled in the last online time of " + filled + " member(s)");
        } catch (SQLException ex) {
            getLogger().log(Level.SEVERE, "Could not load clans, GenClans is disabled", ex);
            database.close();
            database = null;
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        points = new PointsService(manager, database, events, System::currentTimeMillis, pointsConfig,
                new PointsAnnouncer(this));
        // GenPvP: Danh Vọng only comes from payouts (GenEvents), never from kills / sources
        points.earning(false);
        try {
            points.daily().load();
        } catch (SQLException ex) {
            getLogger().log(Level.WARNING, "Could not read today's point counters, they start at 0", ex);
        }
        pruneLog();
        if (Bukkit.getPluginManager().isPluginEnabled("LuckPerms")) hookLuckPerms();
        if (Bukkit.getPluginManager().isPluginEnabled("Vault")) hookVault();
        if (Bukkit.getPluginManager().isPluginEnabled("ItemsAdder")) hookItemsAdder();

        killEvents = new KillEventManager(this::pointsConfig, events, System::currentTimeMillis, (task, delay) -> {
            var handle = getServer().getScheduler().runTaskLater(this, task, Math.max(1, delay / 50));
            return handle::cancel;
        });
        killFeedback = new KillFeedback(this, dataFile("antialt.log"));
        kills = new KillProcessor(manager, points, new KillRules(settings.antiFarm()), killEvents, killFeedback,
                System::currentTimeMillis);
        kills.staffWindow(Math.max(600, settings.antiFarm().networkWindow()));

        service = new ClanServiceImpl(index, this::roles);
        service.permissions((player, perm) -> {
            com.dex.genclans.clan.ClanData c = manager.of(player);
            var rp = com.dex.genclans.clan.RolePermission.parse(perm);
            return c != null && rp.isPresent() && manager.can(c, player, rp.get());
        });
        pointsApi = new ClanPointsImpl(() -> points, Bukkit::isPrimaryThread,
                task -> Bukkit.getScheduler().runTask(this, task), getLogger());
        getServer().getServicesManager().register(ClanService.class, service, this, ServicePriority.Normal);
        pointsApi.killEvents(killEvents);
        getServer().getServicesManager().register(ClanPoints.class, pointsApi, this, ServicePriority.Normal);
        prompts = new ChatPrompt(System::currentTimeMillis, settings.promptTimeoutSeconds(), settings.cancelWords());
        playerSettings = new PlayerSettingsStore(database);
        clanChat = new ClanChat(this);
        actions = new ClanActions(this);
        guis = new Guis(this);
        adminCommand = new ClanAdminCommand(this);
        genActions = new com.dex.genclans.command.GenActions(this);
        clanHome = new com.dex.genclans.command.ClanHome(this);
        clanVault = new com.dex.genclans.vault.ClanVault(this);
        getServer().getPluginManager().registerEvents(clanVault, this);
        getServer().getScheduler().runTaskTimer(this, clanVault::saveAll, 1200L, 1200L);
        service.vault(clanVault::deposit);
        service.history(manager.history());
        vaultLog = new com.dex.genclans.vault.VaultLog(this);
        getServer().getPluginManager().registerEvents(vaultLog, this);
        command("clan", new ClanCommand(this));
        command("cc", new ClanChatCommand(this));
        command("clanadmin", adminCommand);
        adminCommand.registerPoints(new PointsCommand(this));
        adminCommand.register("killevent", new KillEventCommand(this));
        adminCommand.register("icon", new IconCommand(this));
        adminCommand.register("history", new com.dex.genclans.command.HistoryCommand(this));

        var pm = getServer().getPluginManager();
        pm.registerEvents(new SessionListener(manager, notices, points), this);
        pm.registerEvents(new PromptListener(this, prompts), this);
        pm.registerEvents(new ChatListener(this), this);
        pm.registerEvents(new MenuListener(), this);
        pm.registerEvents(new CombatListener(this), this);
        getServer().getScheduler().runTaskTimer(this, prompts::expire, 20L, 20L);
        getServer().getScheduler().runTaskTimer(this, allies::expire, 20L, 20L);
        getServer().getScheduler().runTaskTimer(this, this::pruneLog, 72_000L, 72_000L);
        backups = new Backups(database, getDataFolder(), () -> settings.backup(), () -> pointsConfig.zone(),
                System::currentTimeMillis, getLogger());
        // first check one minute after start-up, then hourly: today's copy is made once, soon after 0h
        getServer().getScheduler().runTaskTimer(this, backups::runIfDue, 1_200L, 72_000L);
        getServer().getScheduler().runTaskTimer(this, () -> {
            kills.cleanup();
            points.cleanup();
        }, 6_000L, 6_000L);
        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) registerPlaceholders();
        // after every plugin is enabled: GenCore may load after GenClans
        getServer().getScheduler().runTask(this, () -> {
            if (Bukkit.getPluginManager().isPluginEnabled("GenCore")) hookGenCore();
        });
        for (Player p : Bukkit.getOnlinePlayers()) {
            manager.onJoin(p.getUniqueId());
            playerSettings.load(p.getUniqueId());
        }
        getLogger().info("GenClans " + getPluginMeta().getVersion() + " enabled");
    }

    /** Separate method: Vault classes are only loaded when Vault is installed (member slots). */
    private void hookVault() {
        try {
            economy = com.dex.genclans.hook.VaultEconomy.create();
            if (economy == null) getLogger().warning("Vault has no economy plugin: member slots cannot be bought");
            else getLogger().info("Hooked into Vault: member slots are bought with money");
        } catch (Throwable t) {
            getLogger().log(Level.WARNING, "Could not hook into Vault, member slots cannot be bought", t);
        }
    }

    /** Separate method: GenCore classes are only loaded when GenCore is installed (Clan group of the main menu). */
    private void hookGenCore() {
        try {
            clanTabs = com.dex.genclans.gencore.ClanTabs.register(this);
            getLogger().info("Hooked into GenCore: clan tabs added to the main menu");
            try {
                // owner 01/12/2026: clan homes go with the old map
                getServer().getPluginManager().registerEvents(new com.dex.genclans.gencore.MapResetHomes(this), this);
            } catch (NoClassDefFoundError older) {
                getLogger().warning("GenCore is older than MapResetEvent: clan homes are not cleared on a map reset");
            }
        } catch (Throwable t) {
            getLogger().log(Level.WARNING, "Could not add the clan tabs to GenCore's menu", t);
        }
    }

    /** Separate method: LuckPerms classes are only loaded when LuckPerms is installed (§6). */
    private void hookLuckPerms() {
        try {
            com.dex.genclans.hook.LuckPermsHook hook = com.dex.genclans.hook.LuckPermsHook.register(this, manager);
            if (hook == null) {
                getLogger().warning("LuckPerms is enabled but the API is unavailable: member limits won't auto-refresh");
                return;
            }
            luckPermsHook = hook;
            getLogger().info("Hooked into LuckPerms: member limits refresh on permission changes");
        } catch (Throwable t) {
            getLogger().log(Level.WARNING, "Could not hook into LuckPerms, member limits won't auto-refresh", t);
        }
    }

    /** Clan shield icons come from ItemsAdder font images; refreshed whenever ItemsAdder (re)loads its data. */
    private void hookItemsAdder() {
        itemsAdder = ItemsAdderHook.create(this);
        if (itemsAdder == null) return;
        itemsAdder.onLoad(this::rebuildIcons);
        rebuildIcons();
        getLogger().info("Hooked into ItemsAdder: clan shield icons enabled");
    }

    /** Main thread: re-reads the icon characters (after an ItemsAdder load or a reload). */
    public void rebuildIcons() {
        iconGlyphs.rebuild(icons, itemsAdder);
    }

    /** Separate method: PlaceholderAPI classes are only loaded when the plugin is installed. */
    private void registerPlaceholders() {
        try {
            com.dex.genclans.hook.PlaceholderHook hook = new com.dex.genclans.hook.PlaceholderHook(
                    new com.dex.genclans.hook.PlaceholderValues(this), getPluginMeta().getVersion());
            if (hook.register()) {
                placeholderHook = hook;
                getLogger().info("Registered PlaceholderAPI expansion 'genclans'");
            } else {
                getLogger().warning("Could not register the PlaceholderAPI expansion 'genclans'");
            }
        } catch (Throwable t) {
            getLogger().log(Level.WARNING, "Could not register the PlaceholderAPI expansion", t);
        }
    }

    private void command(String name, TabExecutor executor) {
        PluginCommand command = getCommand(name);
        if (command == null) {
            getLogger().severe("Command /" + name + " missing from plugin.yml");
            return;
        }
        command.setExecutor(executor);
        command.setTabCompleter(executor);
    }

    @Override
    public void onDisable() {
        if (clanHome != null) clanHome.shutdown();
        // vault log rows of players still in a vault, while the database queue still runs
        if (vaultLog != null) vaultLog.shutdown();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof Menu) p.closeInventory();
        }
        if (prompts != null) prompts.clear();
        if (placeholderHook != null) {
            try {
                ((com.dex.genclans.hook.PlaceholderHook) placeholderHook).unregister();
            } catch (Throwable ignored) {
                // PlaceholderAPI may already be disabled
            }
            placeholderHook = null;
        }
        if (luckPermsHook != null) {
            try {
                ((com.dex.genclans.hook.LuckPermsHook) luckPermsHook).close();
            } catch (Throwable ignored) {
                // LuckPerms may already be disabled
            }
            luckPermsHook = null;
        }
        if (clanVault != null) clanVault.saveAll();
        if (clanTabs != null) {
            try {
                ((com.dex.genclans.gencore.ClanTabs) clanTabs).unregister();
            } catch (Throwable ignored) {
                // GenCore already gone
            }
        }
        if (killEvents != null) killEvents.stop();
        if (killFeedback != null) killFeedback.close();
        getServer().getServicesManager().unregisterAll(this);
        if (manager != null && database != null) {
            for (Player p : Bukkit.getOnlinePlayers()) manager.seen(p.getUniqueId());
        }
        if (database != null) {
            database.close();
            database = null;
        }
    }

    /** Loads every YAML file; on failure the previous snapshots stay in use. */
    public boolean loadConfigs() {
        try {
            com.dex.genclans.config.AllyOpenMigration.run(getDataFolder(), getLogger());
            YamlConfiguration configYaml = YamlFiles.load(this, Settings.FILE);
            Settings newSettings = Settings.from(configYaml);
            com.dex.genclans.config.GenSettings newGen = com.dex.genclans.config.GenSettings.from(configYaml);
            Messages newMessages = Messages.from(YamlFiles.loadText(this, Messages.FILE));
            Sounds newSounds = Sounds.from(YamlFiles.load(this, Sounds.FILE), getLogger());
            RoleRegistry newRoles = RoleRegistry.from(YamlFiles.load(this, RoleRegistry.FILE), getLogger());
            Perks newPerks = Perks.from(YamlFiles.load(this, Perks.FILE));
            PointsMigration.upgrade(this);
            PointsConfig newPoints = PointsConfig.from(YamlFiles.load(this, PointsConfig.FILE), getLogger());
            Icons newIcons = Icons.from(YamlFiles.loadText(this, Icons.FILE), getLogger());
            MenuConfig newMenus = MenuConfig.load(this);
            settings = newSettings;
            genSettings = newGen;
            messages = newMessages;
            sounds = newSounds;
            roles = newRoles;
            perks = newPerks;
            pointsConfig = newPoints;
            icons = newIcons;
            if (itemsAdder != null) rebuildIcons();
            if (points != null) points.configure(newPoints);
            menus = newMenus;
            if (manager != null) {
                manager.reconfigure(newRoles, newSettings.defaultFriendlyFire());
                manager.defaultIcon(newIcons.defaultIcon());
                limits.perks(newPerks);
                invites.configure(newSettings.inviteExpirySeconds(), newSettings.inviteMaxPending());
            }
            if (prompts != null) prompts.configure(newSettings.promptTimeoutSeconds(), newSettings.cancelWords());
            if (kills != null) {
                kills.rules().configure(newSettings.antiFarm());
                kills.staffWindow(Math.max(600, newSettings.antiFarm().networkWindow()));
            }
            return true;
        } catch (RuntimeException ex) {
            getLogger().log(Level.SEVERE, "Configuration error", ex);
            return false;
        }
    }

    /** {@code /clanadmin reload}: every file; the old configuration stays when one fails. */
    public boolean reload() {
        return loadConfigs();
    }

    /** Notices (kicked, clan disbanded...) waiting this long for an offline player are dropped. */
    private static final int NOTICE_KEEP_DAYS = 30;

    /**
     * Deletes {@code points_log} rows older than {@code log-keep-days}, clan history older than
     * {@code history.keep-days} and notices older than 30 days (at start-up, then hourly).
     */
    private void pruneLog() {
        if (database == null) return;
        long now = System.currentTimeMillis();
        int days = pointsConfig.logKeepDays();
        if (days > 0) database.pruneLog(now - days * 86_400_000L);
        database.pruneHistory(now - settings.historyKeepDays() * 86_400_000L);
        database.pruneNotices(now - NOTICE_KEEP_DAYS * 86_400_000L);
    }

    public Icons icons() {
        return icons;
    }

    public IconGlyphs iconGlyphs() {
        return iconGlyphs;
    }

    /** {@code null} without ItemsAdder. */
    public ItemsAdderHook itemsAdder() {
        return itemsAdder;
    }

    public KillEventManager killEvents() {
        return killEvents;
    }

    public KillProcessor kills() {
        return kills;
    }

    public PointsService points() {
        return points;
    }

    public ClanPointsImpl pointsApi() {
        return pointsApi;
    }

    /** GenPvP settings of config.yml: alliances, member slots. */
    public com.dex.genclans.config.GenSettings genSettings() {
        return genSettings;
    }

    public com.dex.genclans.clan.AllyService allies() {
        return allies;
    }

    public com.dex.genclans.vault.ClanVault clanVault() {
        return clanVault;
    }

    public com.dex.genclans.command.ClanHome clanHome() {
        return clanHome;
    }

    public com.dex.genclans.command.GenActions genActions() {
        return genActions;
    }

    /** Vault money, {@code null} without Vault or an economy plugin. */
    public com.dex.genclans.hook.VaultEconomy economy() {
        return economy;
    }

    public PointsConfig pointsConfig() {
        return pointsConfig;
    }

    public ClanServiceImpl service() {
        return service;
    }

    public ChatPrompt prompts() {
        return prompts;
    }

    public PlayerSettingsStore playerSettings() {
        return playerSettings;
    }

    public ClanChat clanChat() {
        return clanChat;
    }

    public ClanActions actions() {
        return actions;
    }

    public Guis guis() {
        return guis;
    }

    public ClanAdminCommand adminCommand() {
        return adminCommand;
    }

    public Settings settings() {
        return settings;
    }

    public Messages messages() {
        return messages;
    }

    public Sounds sounds() {
        return sounds;
    }

    public MenuConfig menus() {
        return menus;
    }

    public RoleRegistry roles() {
        return roles;
    }

    public Perks perks() {
        return perks;
    }

    public ClanManager manager() {
        return manager;
    }

    public ClanIndex index() {
        return index;
    }

    public Database database() {
        return database;
    }
}
