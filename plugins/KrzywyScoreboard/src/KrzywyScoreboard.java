package com.imperatorkrzywy.scoreboard;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.lang.reflect.Method;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Team;
import org.bukkit.scoreboard.Scoreboard;

public final class KrzywyScoreboard extends JavaPlugin implements Listener {
    private static final String[] LABELS = {
        "Czas gry", "Śmierci", "Zabite moby", "Zabici gracze", "Online", "Monety"
    };
    private static final int ROW_COUNT = LABELS.length + 5;
    private final Map<UUID, RankingCategory> selectedRankings = new HashMap<>();
    private final Map<RankingCategory, List<RankingEntry>> sidebarRankings =
            new java.util.EnumMap<>(RankingCategory.class);
    private final Set<RankingCategory> refreshingRankings = new HashSet<>();
    private final Map<UUID, Sidebar> sidebars = new HashMap<>();
    private final Map<UUID, ProfileView> profiles = new HashMap<>();
    private final Set<String> hidden = new HashSet<>();
    private final Set<CommandSender> rankingRequests = new HashSet<>();
    private Plugin coinsPlugin;
    private Method coinsBalanceMethod;

    @Override
    public void onEnable() {
        hidden.addAll(getConfig().getStringList("hidden"));
        connectCoinsApi();
        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (Player player : Bukkit.getOnlinePlayers()) {
                Sidebar sidebar = sidebars.get(player.getUniqueId());
                if (sidebar != null && player.getScoreboard() == sidebar.board()) {
                    update(player, sidebar.objective());
                }
            }
        }, 20L, 20L);
        Bukkit.getOnlinePlayers().forEach(this::show);
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            Set<RankingCategory> categories = new HashSet<>();
            for (UUID id : sidebars.keySet()) {
                categories.add(selectedRankings.getOrDefault(id, RankingCategory.CZAS));
            }
            categories.forEach(this::refreshSidebarRanking);
        }, 20L, 1200L);
    }

    @Override
    public void onDisable() {
        Bukkit.getOnlinePlayers().forEach(this::hide);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTask(this, () -> {
            if (player.isOnline()) {
                show(player);
            }
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        hide(event.getPlayer());
        selectedRankings.remove(event.getPlayer().getUniqueId());
    }

    private boolean show(Player player) {
        if (hidden.contains(player.getUniqueId().toString())) {
            return false;
        }
        Scoreboard previous = player.getScoreboard();
        if (previous != Bukkit.getScoreboardManager().getMainScoreboard()
                || previous.getObjective(DisplaySlot.SIDEBAR) != null) {
            return false;
        }
        Scoreboard board = Bukkit.getScoreboardManager().getNewScoreboard();
        Component title = title("Armia Krzywego");
        Objective objective = board.registerNewObjective("krzywy_stats", Criteria.DUMMY, title);
        objective.numberFormat(NumberFormat.blank());
        objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        for (int i = 0; i < ROW_COUNT; i++) {
            String entry = "§" + Integer.toHexString(i);
            Team row = board.registerNewTeam("krzywy_row_" + i);
            row.addEntry(entry);
            objective.getScore(entry).setScore(ROW_COUNT - i);
        }
        update(player, objective);
        player.setScoreboard(board);
        sidebars.put(player.getUniqueId(), new Sidebar(board, objective, previous));
        RankingCategory category = selectedRankings.getOrDefault(player.getUniqueId(), RankingCategory.CZAS);
        if (!sidebarRankings.containsKey(category)) {
            refreshSidebarRanking(category);
        }
        return true;
    }

    private void hide(Player player) {
        profiles.remove(player.getUniqueId());
        Sidebar sidebar = sidebars.remove(player.getUniqueId());
        if (sidebar != null && player.getScoreboard() == sidebar.board()) {
            player.setScoreboard(sidebar.previous());
        }
    }

    private void update(Player player, Objective objective) {
        ProfileView profile = profiles.get(player.getUniqueId());
        String[] stats = profile == null ? readStats(player) : profile.stats;
        if (profile != null) {
            Player online = Bukkit.getPlayer(profile.id);
            if (online != null) {
                stats = profile.stats = readStats(online);
            }
        }
        String[] values = {
            stats[0], stats[1], stats[2], stats[3],
            Bukkit.getOnlinePlayers().size() + "/" + Bukkit.getMaxPlayers(),
            coinBalance(profile == null ? player.getUniqueId() : profile.id)
        };
        for (int i = 0; i < LABELS.length; i++) {
            setRow(objective, i, Component.text(LABELS[i] + "  ", NamedTextColor.GRAY)
                    .append(Component.text(values[i], NamedTextColor.WHITE)));
        }
        RankingCategory category = selectedRankings.getOrDefault(player.getUniqueId(), RankingCategory.CZAS);
        List<RankingEntry> ranking = sidebarRankings.get(category);
        int first = LABELS.length + 2;
        setRow(objective, first - 1, title("TOP 3 · " + category.label));
        for (int i = 0; i < 3; i++) {
            Component line = Component.empty();
            if (ranking != null && i < ranking.size()) {
                RankingEntry entry = ranking.get(i);
                line = Component.text((i + 1) + ". " + entry.name() + "  ", NamedTextColor.GRAY)
                        .append(Component.text(category.format(entry.value()), NamedTextColor.WHITE));
            } else if (i == 0) {
                line = Component.text(ranking == null ? "Wczytywanie…" : "Brak wyników",
                        NamedTextColor.GRAY);
            }
            setRow(objective, first + i, line);
        }
    }

    private void connectCoinsApi() {
        Plugin candidate = Bukkit.getPluginManager().getPlugin("KrzywyCoins");
        if (candidate == null || !candidate.isEnabled()) return;
        try {
            coinsBalanceMethod = candidate.getClass().getMethod("getBalance", UUID.class);
            coinsPlugin = candidate;
        } catch (ReflectiveOperationException ex) {
            getLogger().warning("KrzywyCoins nie udostępnia API salda; pole Monety pozostanie puste.");
        }
    }

    private String coinBalance(UUID player) {
        if (coinsPlugin == null || coinsBalanceMethod == null || !coinsPlugin.isEnabled()) return "—";
        try {
            Object value = coinsBalanceMethod.invoke(coinsPlugin, player);
            if (value instanceof Number amount) {
                return java.text.NumberFormat.getIntegerInstance(java.util.Locale.forLanguageTag("pl-PL"))
                    .format(amount.longValue());
            }
        } catch (ReflectiveOperationException ex) {
            coinsPlugin = null;
            coinsBalanceMethod = null;
            getLogger().warning("Nie udało się odczytać salda KrzywyCoins: " + ex.getMessage());
        }
        return "—";
    }

    private static void setRow(Objective objective, int index, Component line) {
        Team row = objective.getScoreboard().getTeam("krzywy_row_" + index);
        if (!line.equals(row.prefix())) {
            row.prefix(line);
        }
    }

    private void refreshSidebarRanking(RankingCategory category) {
        if (!refreshingRankings.add(category)) {
            return;
        }
        OfflinePlayer[] players = Bukkit.getOfflinePlayers();
        List<RankingEntry> entries = new ArrayList<>();
        new BukkitRunnable() {
            private int next;

            @Override
            public void run() {
                try {
                    int end = Math.min(next + 4, players.length);
                    for (; next < end; next++) {
                        OfflinePlayer player = players[next];
                        String name = player.getName();
                        if (name != null) {
                            int value = player.getStatistic(category.statistic);
                            if (value > 0) {
                                entries.add(new RankingEntry(name, value));
                            }
                        }
                    }
                    if (next == players.length) {
                        entries.sort(Comparator.comparingInt(RankingEntry::value).reversed()
                                .thenComparing(RankingEntry::name));
                        sidebarRankings.put(category, List.copyOf(entries.subList(0, Math.min(3, entries.size()))));
                        refreshingRankings.remove(category);
                        cancel();
                    }
                } catch (RuntimeException ex) {
                    refreshingRankings.remove(category);
                    cancel();
                    getLogger().log(java.util.logging.Level.WARNING, "Błąd odczytu rankingu bocznego", ex);
                }
            }
        }.runTaskTimer(this, 1L, 1L);
    }

    private static String[] readStats(OfflinePlayer player) {
        return new String[] {
            playTime(player.getStatistic(Statistic.PLAY_ONE_MINUTE)),
            Integer.toString(player.getStatistic(Statistic.DEATHS)),
            Integer.toString(player.getStatistic(Statistic.MOB_KILLS)),
            Integer.toString(player.getStatistic(Statistic.PLAYER_KILLS))
        };
    }

    private boolean viewProfile(Player viewer, String name) {
        OfflinePlayer target = Bukkit.getPlayerExact(name);
        if (target == null) {
            for (OfflinePlayer candidate : Bukkit.getOfflinePlayers()) {
                if (name.equalsIgnoreCase(candidate.getName())) {
                    target = candidate;
                    break;
                }
            }
        }
        if (target == null) {
            viewer.sendMessage("Nie znaleziono gracza: " + name);
            return true;
        }
        UUID id = viewer.getUniqueId();
        Sidebar sidebar = sidebars.get(id);
        if (sidebar == null || viewer.getScoreboard() != sidebar.board()) {
            viewer.sendMessage("Najpierw włącz swój panel komendą /krscoreboard.");
            return true;
        }
        profiles.put(id, new ProfileView(target.getUniqueId(), readStats(target)));
        sidebar.objective().displayName(title(target.getName()));
        update(viewer, sidebar.objective());
        return true;
    }

    private static Component title(String text) {
        return Component.text(text, NamedTextColor.GOLD).decorate(TextDecoration.BOLD);
    }

    private static String playTime(int ticks) {
        int minutes = ticks / 1200;
        return (minutes / 60) + " h " + (minutes % 60) + " min";
    }

    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) return List.of();
        List<String> choices = command.getName().equals("krscoreboard")
            ? Bukkit.getOnlinePlayers().stream().map(Player::getName).toList()
            : List.of("playtime", "deaths", "mobs", "pvp");

        String prefix = args.length == 0 ? "" : args[args.length - 1].toLowerCase(java.util.Locale.ROOT);
        return choices.stream().filter(value -> value.toLowerCase(java.util.Locale.ROOT).startsWith(prefix)).toList();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String categoryArg = args.length == 0 ? "czas" : switch (args[0].toLowerCase(java.util.Locale.ROOT)) {
            case "playtime" -> "czas";
            case "deaths" -> "smierci";
            case "mobs" -> "moby";
            default -> args[0].toLowerCase(java.util.Locale.ROOT);
        };
        if (command.getName().equals("kranking")) {
            if (!(sender instanceof Player player) || args.length != 1) {
                return false;
            }
            RankingCategory category;
            try {
                category = RankingCategory.valueOf(categoryArg.toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                return false;
            }
            selectedRankings.put(player.getUniqueId(), category);
            if (!sidebarRankings.containsKey(category)) {
                refreshSidebarRanking(category);
            }
            Sidebar sidebar = sidebars.get(player.getUniqueId());
            if (sidebar != null && player.getScoreboard() == sidebar.board()) {
                update(player, sidebar.objective());
            }
            player.sendMessage("Ranking boczny · " + category.label);
            return true;
        }
        if (command.getName().equals("krtop")) {
            if (args.length > 1) {
                return false;
            }
            String category = categoryArg;
            Statistic statistic = switch (category) {
                case "czas" -> Statistic.PLAY_ONE_MINUTE;
                case "smierci" -> Statistic.DEATHS;
                case "moby" -> Statistic.MOB_KILLS;
                case "pvp" -> Statistic.PLAYER_KILLS;
                default -> null;
            };
            if (statistic == null) {
                return false;
            }
            rank(sender, statistic, category);
            return true;
        }
        if (args.length > 1) {
            return false;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Tę komendę można wykonać w grze.");
            return true;
        }
        UUID uuid = player.getUniqueId();
        if (args.length == 1) {
            return viewProfile(player, args[0]);
        }
        if (profiles.remove(uuid) != null) {
            Sidebar sidebar = sidebars.get(uuid);
            if (sidebar != null && player.getScoreboard() == sidebar.board()) {
                sidebar.objective().displayName(title("Armia Krzywego"));
                update(player, sidebar.objective());
                return true;
            }
        }
        String id = player.getUniqueId().toString();
        if (hidden.remove(id) || !sidebars.containsKey(player.getUniqueId())
                || player.getScoreboard() != sidebars.get(player.getUniqueId()).board()) {
            if (show(player)) {
                player.sendMessage("Scoreboard włączony.");
            } else {
                player.sendMessage("Twój scoreboard jest już obsługiwany przez serwer lub inny plugin.");
            }
        } else {
            hidden.add(id);
            hide(player);
            player.sendMessage("Scoreboard ukryty.");
        }
        getConfig().set("hidden", hidden.stream().sorted().toList());
        saveConfig();
        return true;
    }

    private void rank(CommandSender sender, Statistic statistic, String category) {
        if (!rankingRequests.add(sender)) {
            sender.sendMessage("Twój ranking jest już wczytywany.");
            return;
        }
        OfflinePlayer[] players = Bukkit.getOfflinePlayers();
        List<RankingEntry> entries = new ArrayList<>();
        new BukkitRunnable() {
            private int next;

            @Override
            public void run() {
                try {
                    int end = Math.min(next + 8, players.length);
                    for (; next < end; next++) {
                        OfflinePlayer profile = players[next];
                        String name = profile.getName();
                        if (name != null) {
                            int value = profile.getStatistic(statistic);
                            if (value > 0) {
                                entries.add(new RankingEntry(name, value));
                            }
                        }
                    }
                    if (next == players.length) {
                        sender.sendMessage(Component.text("Armia Krzywego · TOP 10 · " + category,
                                NamedTextColor.GOLD));
                        if (entries.isEmpty()) {
                            sender.sendMessage("Brak wyników w tej kategorii.");
                        }
                        entries.sort(Comparator.comparingInt(RankingEntry::value).reversed()
                                .thenComparing(RankingEntry::name));
                        for (int i = 0; i < Math.min(10, entries.size()); i++) {
                            RankingEntry entry = entries.get(i);
                            String value = statistic == Statistic.PLAY_ONE_MINUTE
                                    ? playTime(entry.value()) : Integer.toString(entry.value());
                            sender.sendMessage((i + 1) + ". " + entry.name() + " · " + value);
                        }
                        finish();
                    }
                } catch (RuntimeException exception) {
                    finish();
                    sender.sendMessage("Nie udało się odczytać rankingu.");
                    getLogger().log(java.util.logging.Level.WARNING, "Błąd odczytu rankingu", exception);
                }
            }

            private void finish() {
                rankingRequests.remove(sender);
                cancel();
            }
        }.runTaskTimer(this, 1L, 1L);
    }

    private enum RankingCategory {
        CZAS("Czas gry", Statistic.PLAY_ONE_MINUTE),
        SMIERCI("Śmierci", Statistic.DEATHS),
        MOBY("Zabite moby", Statistic.MOB_KILLS),
        PVP("PvP", Statistic.PLAYER_KILLS);

        private final String label;
        private final Statistic statistic;

        RankingCategory(String label, Statistic statistic) {
            this.label = label;
            this.statistic = statistic;
        }

        private String format(int value) {
            return this == CZAS ? playTime(value) : Integer.toString(value);
        }
    }

    private static final class ProfileView {
        private final UUID id;
        private String[] stats;

        private ProfileView(UUID id, String[] stats) {
            this.id = id;
            this.stats = stats;
        }
    }

    private record Sidebar(Scoreboard board, Objective objective, Scoreboard previous) {}
    private record RankingEntry(String name, int value) {}
}
