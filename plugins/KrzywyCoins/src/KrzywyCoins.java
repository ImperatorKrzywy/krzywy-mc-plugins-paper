package pl.krzywy.coins;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.time.LocalDate;
import java.time.ZoneId;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.plugin.java.JavaPlugin;

public final class KrzywyCoins extends JavaPlugin implements Listener {
    private final Map<UUID, Long> balances = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();
    private final Set<String> paidAwards = new HashSet<>();
    private static final class Playtime {
        long totalActiveSeconds;
        long dailyActiveSeconds;
        LocalDate day;
        int lifetimeStage;
        int dailyStage;
    }
    private final Map<UUID, Playtime> playtime = new HashMap<>();
    private final Map<UUID, Long> lastActivity = new HashMap<>();
    private File dataFile;
    private CoinShop shop;
    private DailyGacha dailyGacha;
    private ZoneId playtimeZone = ZoneId.of("Europe/Warsaw");
    private long inactivityMillis = 600_000L;
    private long lastSaveAt;

    @Override public void onEnable() {
        saveDefaultConfig();
        dataFile = new File(getDataFolder(), "monety.yml");
        shop = new CoinShop(this);
        dailyGacha = new DailyGacha(this);
        loadData();
        configurePlaytime();
        Objects.requireNonNull(getCommand("monety")).setExecutor(this);
        for (String command : List.of("sklep", "plecak", "schowek"))
            Objects.requireNonNull(getCommand(command)).setExecutor(shop);
        getServer().getPluginManager().registerEvents(shop, this);
        getServer().getPluginManager().registerEvents(dailyGacha, this);
        for (String command : List.of("codzienna", "gacha"))
            Objects.requireNonNull(getCommand(command)).setExecutor(dailyGacha);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::tickPlaytime, 20L, 20L);
        lastSaveAt = System.currentTimeMillis();
    }

    @Override public void onDisable() {
        if (shop != null) shop.closeAll();
        if (dailyGacha != null) dailyGacha.closeAll();
        saveData();
    }

    @EventHandler public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        names.put(id, player.getName());
        balances.putIfAbsent(id, 0L);
        Playtime stats = playtime.computeIfAbsent(id, ignored -> new Playtime());
        lastActivity.put(id, System.currentTimeMillis());
        rollDaily(stats, LocalDate.now(playtimeZone));
        saveData();
    }

    @EventHandler public void onQuit(PlayerQuitEvent event) {
        lastActivity.remove(event.getPlayer().getUniqueId());
        saveData();
    }

    @EventHandler public void onMove(PlayerMoveEvent event) {
        if (event.getTo() == null) return;
        var from = event.getFrom();
        var to = event.getTo();
        if (from.getBlockX() != to.getBlockX() || from.getBlockY() != to.getBlockY()
            || from.getBlockZ() != to.getBlockZ()) markActive(event.getPlayer());
    }

    @EventHandler public void onInteract(PlayerInteractEvent event) { markActive(event.getPlayer()); }
    @EventHandler public void onHeld(PlayerItemHeldEvent event) { markActive(event.getPlayer()); }
    @EventHandler public void onInventoryClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player player) markActive(player);
    }

    private void markActive(Player player) {
        lastActivity.put(player.getUniqueId(), System.currentTimeMillis());
    }

    private void configurePlaytime() {
        String zone = getConfig().getString("playtime.timezone", "Europe/Warsaw");
        try { playtimeZone = ZoneId.of(zone); }
        catch (RuntimeException ex) {
            playtimeZone = ZoneId.of("Europe/Warsaw");
            getLogger().warning("Nieznana strefa czasu playtime.timezone: " + zone + ". Używam Europe/Warsaw.");
        }
        inactivityMillis = Math.max(60, getConfig().getLong("playtime.afk-timeout-seconds", 600)) * 1000L;
    }

    private void tickPlaytime() {
        if (!getConfig().getBoolean("playtime.enabled", true)) return;
        long now = System.currentTimeMillis();
        LocalDate today = LocalDate.now(playtimeZone);
        boolean changed = false;
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            Playtime stats = playtime.computeIfAbsent(id, ignored -> new Playtime());
            if (rollDaily(stats, today)) changed = true;
            if (now - lastActivity.getOrDefault(id, now) > inactivityMillis) continue;
            stats.totalActiveSeconds++;
            stats.dailyActiveSeconds++;
            dailyGacha.notifyReady(player, today, stats.dailyActiveSeconds);
            changed = true;
            changed |= checkPlaytimeRewards(player, stats, today);
        }
        if (changed && now - lastSaveAt >= 60_000L) saveData();
    }

    private boolean rollDaily(Playtime stats, LocalDate today) {
        if (today.equals(stats.day)) return false;
        stats.day = today;
        stats.dailyActiveSeconds = 0;
        stats.dailyStage = 0;
        return true;
    }

    private boolean checkPlaytimeRewards(Player player, Playtime stats, LocalDate today) {
        boolean rewarded = false;
        rewarded |= payMilestones(player, stats, false, today);
        rewarded |= payMilestones(player, stats, true, today);
        return rewarded;
    }

    private boolean payMilestones(Player player, Playtime stats, boolean daily, LocalDate today) {
        String root = daily ? "playtime.daily" : "playtime.lifetime";
        long seconds = daily ? stats.dailyActiveSeconds : stats.totalActiveSeconds;
        int stage = daily ? stats.dailyStage : stats.lifetimeStage;
        int maxStage = Math.max(1, Math.min(40, getConfig().getInt(root + ".max-stage", daily ? 5 : 20)));
        long firstMinutes = Math.max(1, getConfig().getLong(root + ".first-threshold-minutes", daily ? 30 : 60));
        long firstReward = Math.max(1, getConfig().getLong(root + ".first-reward", daily ? 8 : 15));
        double multiplier = getConfig().getDouble(root + ".multiplier", 2.0);
        if (!Double.isFinite(multiplier) || multiplier < 1.0 || multiplier > 10.0) multiplier = 2.0;
        boolean changed = false;
        while (stage < maxStage) {
            int next = stage + 1;
            long threshold = scaled(firstMinutes * 60L, multiplier, next - 1);
            if (seconds < threshold) break;
            long reward = scaled(firstReward, multiplier, next - 1);
            String key = daily ? "playtime:daily:" + today + ":" + next : "playtime:lifetime:" + next;
            award(player.getUniqueId(), reward, key);
            stage = next;
            changed = true;
        }
        if (daily) stats.dailyStage = stage;
        else stats.lifetimeStage = stage;
        return changed;
    }

    private long scaled(long base, double multiplier, int exponent) {
        double value = base * Math.pow(multiplier, exponent);
        return !Double.isFinite(value) || value >= 1_000_000_000L ? 1_000_000_000L : Math.max(1, (long) value);
    }

    private void award(UUID player, long amount, String awardId) {
        String key = player + ":" + awardId;
        if (!paidAwards.add(key)) return;
        long current = balance(player);
        balances.put(player, current > Long.MAX_VALUE - amount ? Long.MAX_VALUE : current + amount);
        Player online = Bukkit.getPlayer(player);
        if (online != null) online.sendMessage("Za czas aktywnej gry otrzymujesz " + format(amount) + ".");
        saveData();
    }

    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> choices = new ArrayList<>();
        boolean admin = sender.hasPermission("krzywycoins.admin");
        if (args.length == 1) {
            choices.addAll(List.of("balance", "top", "playtime", "help"));
            if (admin) choices.addAll(List.of("add", "take", "set", "reward"));
        } else if (args.length == 2 && (Set.of("balance", "saldo").contains(args[0].toLowerCase(Locale.ROOT))
            || admin && Set.of("add", "take", "set", "reward", "daj", "zabierz", "ustaw", "nagroda")
                .contains(args[0].toLowerCase(Locale.ROOT)))) {
            choices.addAll(names.values().stream().distinct().sorted(String.CASE_INSENSITIVE_ORDER).toList());
        }

        String prefix = args.length == 0 ? "" : args[args.length - 1].toLowerCase(java.util.Locale.ROOT);
        return choices.stream().filter(value -> value.toLowerCase(java.util.Locale.ROOT).startsWith(prefix)).toList();
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        args = args.clone();
        if (args.length > 0) args[0] = switch (args[0].toLowerCase(java.util.Locale.ROOT)) {
            case "balance" -> "saldo";
            case "playtime" -> "czas";
            case "add" -> "daj";
            case "take" -> "zabierz";
            case "set" -> "ustaw";
            case "reward" -> "nagroda";
            default -> args[0];
        };
        try {
        if (args.length == 0 || args.length == 1 && args[0].equalsIgnoreCase("saldo")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Użycie: /monety saldo <gracz>");
                return true;
            }
            sender.sendMessage("Masz " + format(balance(player.getUniqueId())) + ".");
            return true;
        }

        if (args.length == 2 && args[0].equalsIgnoreCase("saldo")) {
            UUID target = resolve(args[1]);
            if (target == null) {
                sender.sendMessage("Nie znam tego gracza. Użyj jego UUID albo nicku, którym już wchodził na serwer.");
                return true;
            }
            sender.sendMessage(displayName(target) + " ma " + format(balance(target)) + ".");
            return true;
        }

        if (args.length == 1 && args[0].equalsIgnoreCase("top")) {
            var top = balances.entrySet().stream()
                .filter(entry -> entry.getValue() > 0)
                .sorted(Map.Entry.<UUID, Long>comparingByValue().reversed())
                .limit(10).toList();
            sender.sendMessage("── Najbogatsi gracze ──");
            if (top.isEmpty()) sender.sendMessage("Nie ma jeszcze sald do wyświetlenia.");
            for (int i = 0; i < top.size(); i++) {
                var entry = top.get(i);
                sender.sendMessage((i + 1) + ". " + displayName(entry.getKey()) + " — " + format(entry.getValue()));
            }
            return true;
        }

        if (args.length == 1 && args[0].equalsIgnoreCase("czas")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Użycie: /monety czas <gracz>");
                return true;
            }
            Playtime stats = playtime.get(player.getUniqueId());
            if (stats == null) stats = new Playtime();
            sender.sendMessage("Aktywny czas gry: łącznie " + formatTime(stats.totalActiveSeconds)
                + ", dzisiaj " + formatTime(stats.dailyActiveSeconds) + ".");
            return true;
        }

        if (args.length == 4 && args[0].equalsIgnoreCase("nagroda")) {
            if (!isAdmin(sender)) return true;
            UUID target = resolve(args[1]);
            long amount = amount(args[2]);
            String awardId = args[3];
            if (target == null) {
                sender.sendMessage("Nie znaleziono gracza: " + args[1]);
                return true;
            }
            if (!awardId.matches("[A-Za-z0-9_.:-]{1,120}")) {
                sender.sendMessage("Nieprawidłowy identyfikator nagrody.");
                return true;
            }
            String key = target + ":" + awardId;
            long updated = Math.addExact(balance(target), amount);
            if (!paidAwards.add(key)) {
                sender.sendMessage("Ta nagroda była już przyznana.");
                return true;
            }
            balances.put(target, updated);
            saveData();
            sender.sendMessage("Przyznano " + format(amount) + " graczowi " + displayName(target) + ".");
            if (Bukkit.getPlayer(target) != null)
                Bukkit.getPlayer(target).sendMessage("Otrzymujesz " + format(amount) + " za aktywność na serwerze!");
            return true;
        }

        if (args.length == 3 && (args[0].equalsIgnoreCase("daj")
            || args[0].equalsIgnoreCase("zabierz") || args[0].equalsIgnoreCase("ustaw"))) {
            if (!isAdmin(sender)) return true;
            UUID target = resolve(args[1]);
            if (target == null) {
                sender.sendMessage("Nie znaleziono gracza: " + args[1]);
                return true;
            }
            long value = amount(args[2]);
            long current = balance(target);
            if (args[0].equalsIgnoreCase("daj")) balances.put(target, Math.addExact(current, value));
            else if (args[0].equalsIgnoreCase("zabierz")) balances.put(target, Math.max(0, current - value));
            else balances.put(target, value);
            saveData();
            sender.sendMessage("Saldo " + displayName(target) + ": " + format(balance(target)) + ".");
            return true;
        }

        sender.sendMessage("Komendy: /monety, /coins balance [player], /coins top, /coins playtime, /daily, /gacha");
        if (isAdmin(sender))
            sender.sendMessage("Admin: /coins add|take|set <player|UUID> <amount> | /coins reward <player|UUID> <amount> <id>");
        return true;
        } catch (IllegalArgumentException | ArithmeticException ex) {
            sender.sendMessage(ex.getMessage());
            return true;
        }
    }

    private boolean isAdmin(CommandSender sender) {
        if (!(sender instanceof Player) || sender.hasPermission("krzywycoins.admin")) return true;
        sender.sendMessage("Nie masz uprawnień.");
        return false;
    }

    private long amount(String raw) {
        try {
            long value = Long.parseLong(raw);
            if (value < 1 || value > 1_000_000_000L) throw new NumberFormatException();
            return value;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Ilość monet musi być liczbą 1–1 000 000 000.");
        }
    }

    private UUID resolve(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ignored) {
            Player online = Bukkit.getPlayerExact(raw);
            if (online != null) return online.getUniqueId();
            return names.entrySet().stream()
                .filter(entry -> entry.getValue().equalsIgnoreCase(raw))
                .map(Map.Entry::getKey).findFirst().orElse(null);
        }
    }

    public long getBalance(UUID player) { return balance(player); }

    public boolean grantHordeItems(Player player, List<String> items, String award) {
        String key = player.getUniqueId() + ":items:" + award;
        if (paidAwards.contains(key)) return true;
        var provider = Bukkit.getPluginManager().getPlugin("KrzywyItems");
        if (!(provider instanceof com.imperatorkrzywy.krzywyitems.KrzywyItems special) || !provider.isEnabled()) return false;
        var stack = new ArrayList<org.bukkit.inventory.ItemStack>();
        for (String id : items) {
            var item = special.previewItem(id);
            if (item == null) return false;
            stack.add(item);
        }
        var deliveries = stack.stream().map(item -> shop.enqueue(player, item)).toList();
        paidAwards.add(key);
        if (saveData()) return true;
        paidAwards.remove(key);
        deliveries.forEach(id -> shop.removeDelivery(player, id));
        return false;
    }

    public boolean grantRecyclerLeagueReward(UUID player, int amount, String award) {
        String key = player + ":" + award;
        if (paidAwards.contains(key)) return true;
        long previous = balance(player);
        long updated = Math.addExact(previous, amount);
        paidAwards.add(key);
        balances.put(player, updated);
        if (saveData()) return true;
        paidAwards.remove(key);
        balances.put(player, previous);
        return false;
    }

    private long balance(UUID player) { return balances.getOrDefault(player, 0L); }

    private String displayName(UUID player) {
        return names.getOrDefault(player, player.toString());
    }

    private String format(long amount) {
        return amount + (amount == 1 ? " moneta" : amount % 10 >= 2 && amount % 10 <= 4
            && (amount % 100 < 12 || amount % 100 > 14) ? " monety" : " monet");
    }

    private String formatTime(long seconds) {
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        return hours > 0 ? hours + " h " + minutes + " min" : minutes + " min";
    }

    private void loadData() {
        if (!dataFile.exists()) return;
        YamlConfiguration data = YamlConfiguration.loadConfiguration(dataFile);
        ConfigurationSection players = data.getConfigurationSection("gracze");
        if (players != null) for (String raw : players.getKeys(false)) {
            try {
                UUID id = UUID.fromString(raw);
                ConfigurationSection entry = players.getConfigurationSection(raw);
                if (entry == null) continue;
                balances.put(id, Math.max(0, entry.getLong("saldo")));
                String name = entry.getString("nick", "");
                if (!name.isBlank()) names.put(id, name);
            } catch (IllegalArgumentException ignored) {
                getLogger().warning("Pominięto nieprawidłowy UUID w danych: " + raw);
            }
        }
        shop.load(data.getConfigurationSection("sklep"));
        dailyGacha.load(data.getConfigurationSection("kalendarz"));
        paidAwards.addAll(data.getStringList("wyplacone-nagrody"));
        ConfigurationSection tracked = data.getConfigurationSection("czas-gry");
        if (tracked != null) for (String raw : tracked.getKeys(false)) {
            try {
                UUID id = UUID.fromString(raw);
                ConfigurationSection entry = tracked.getConfigurationSection(raw);
                if (entry == null) continue;
                Playtime stats = new Playtime();
                stats.totalActiveSeconds = Math.max(0, entry.getLong("lacznie-sekund"));
                stats.dailyActiveSeconds = Math.max(0, entry.getLong("dzis-sekund"));
                try { stats.day = LocalDate.parse(entry.getString("dzien")); }
                catch (RuntimeException ignored) { stats.day = null; }
                stats.lifetimeStage = Math.max(0, entry.getInt("etap-lacznie"));
                stats.dailyStage = Math.max(0, entry.getInt("etap-dzis"));
                playtime.put(id, stats);
            } catch (IllegalArgumentException ex) {
                getLogger().warning("Pominięto błędny zapis czasu gry: " + raw);
            }
        }
    }

    LocalDate today() { return LocalDate.now(playtimeZone); }

    long activeToday(UUID id) {
        Playtime stats = playtime.get(id);
        return stats != null && today().equals(stats.day) ? stats.dailyActiveSeconds : 0;
    }

    String addGachaDelivery(Player player, ItemStack item) { return shop.enqueue(player, item); }

    void removeGachaDelivery(Player player, String id) { shop.removeDelivery(player, id); }

    void setShopBalance(UUID player, long value) { balances.put(player, value); }

    boolean saveData() {
        YamlConfiguration data = new YamlConfiguration();
        balances.forEach((id, balance) -> {
            data.set("gracze." + id + ".saldo", balance);
            data.set("gracze." + id + ".nick", names.getOrDefault(id, ""));
        });
        data.set("wyplacone-nagrody", new ArrayList<>(paidAwards));
        playtime.forEach((id, stats) -> {
            String path = "czas-gry." + id;
            data.set(path + ".lacznie-sekund", stats.totalActiveSeconds);
            data.set(path + ".dzis-sekund", stats.dailyActiveSeconds);
            data.set(path + ".dzien", stats.day == null ? "" : stats.day.toString());
            data.set(path + ".etap-lacznie", stats.lifetimeStage);
            data.set(path + ".etap-dzis", stats.dailyStage);
        });
        if (shop != null) data.set("sklep", shop.data());
        if (dailyGacha != null) dailyGacha.save(data.createSection("kalendarz"));
        File temp = new File(getDataFolder(), "monety.tmp");
        try {
            getDataFolder().mkdirs();
            data.save(temp);
            Files.move(temp.toPath(), dataFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            lastSaveAt = System.currentTimeMillis();
            return true;
        } catch (IOException ex) {
            getLogger().severe("Nie można zapisać sald monet: " + ex.getMessage());
            return false;
        }
    }
}
