package pl.krzywy.coins;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

public final class KrzywyCoins extends JavaPlugin implements Listener {
    private final Map<UUID, Long> balances = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();
    private final Set<String> paidAwards = new HashSet<>();
    private File dataFile;

    @Override public void onEnable() {
        dataFile = new File(getDataFolder(), "monety.yml");
        loadData();
        Objects.requireNonNull(getCommand("monety")).setExecutor(this);
        getServer().getPluginManager().registerEvents(this, this);
    }

    @Override public void onDisable() {
        saveData();
    }

    @EventHandler public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        names.put(player.getUniqueId(), player.getName());
        balances.putIfAbsent(player.getUniqueId(), 0L);
        saveData();
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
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

        sender.sendMessage("Komendy: /monety, /monety saldo [gracz], /monety top");
        if (isAdmin(sender))
            sender.sendMessage("Admin: /monety daj|zabierz|ustaw <gracz|UUID> <ilość> | /monety nagroda <gracz|UUID> <ilość> <id>");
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

    private long balance(UUID player) { return balances.getOrDefault(player, 0L); }

    private String displayName(UUID player) {
        return names.getOrDefault(player, player.toString());
    }

    private String format(long amount) {
        return amount + (amount == 1 ? " moneta" : amount % 10 >= 2 && amount % 10 <= 4
            && (amount % 100 < 12 || amount % 100 > 14) ? " monety" : " monet");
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
        paidAwards.addAll(data.getStringList("wyplacone-nagrody"));
    }

    private void saveData() {
        YamlConfiguration data = new YamlConfiguration();
        balances.forEach((id, balance) -> {
            data.set("gracze." + id + ".saldo", balance);
            data.set("gracze." + id + ".nick", names.getOrDefault(id, ""));
        });
        data.set("wyplacone-nagrody", new ArrayList<>(paidAwards));
        File temp = new File(getDataFolder(), "monety.tmp");
        try {
            getDataFolder().mkdirs();
            data.save(temp);
            Files.move(temp.toPath(), dataFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) {
            getLogger().severe("Nie można zapisać sald monet: " + ex.getMessage());
        }
    }
}
