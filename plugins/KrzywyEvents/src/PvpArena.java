package pl.krzywy.events;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;

final class PvpArena implements Listener {
    private enum Mode {
        DUEL("1v1", 2), FFA("Każdy na każdego", 2), TEAMS("Drużyny", 4);
        final String label;
        final int minimum;
        Mode(String label, int minimum) { this.label = label; this.minimum = minimum; }
    }

    private static final class Snapshot {
        ItemStack[] contents;
        ItemStack[] armor;
        ItemStack offhand;
        float exp;
        int level;
        int totalExp;
        int food;
        float saturation;
        double health;
        GameMode gameMode;
        Location location;
    }

    private static final class Match {
        final String id = UUID.randomUUID().toString();
        final Mode mode;
        final Set<UUID> alive = new LinkedHashSet<>();
        final Map<UUID, Integer> teams = new HashMap<>();
        Match(Mode mode) { this.mode = mode; }
    }

    private final KrzywyEvents plugin;
    private final Map<Mode, LinkedHashSet<UUID>> queues = new EnumMap<>(Mode.class);
    private final Map<Mode, Long> startsAt = new EnumMap<>(Mode.class);
    private final Map<Mode, Match> active = new EnumMap<>(Mode.class);
    private final Map<UUID, Match> playerMatch = new HashMap<>();
    private final Map<UUID, Snapshot> snapshots = new HashMap<>();
    private final Set<UUID> deadPendingRespawn = new HashSet<>();
    private final File snapshotsFile;
    private final File winsFile;
    private final Map<UUID, Integer> wins = new HashMap<>();
    private World arenaWorld;
    private List<Location> spawns = List.of();
    private List<ItemStack> kit = List.of();
    private int queueSeconds;
    private int winCoins;
    private int participationCoins;
    private int firstWinCoins;
    private int tenWinsCoins;
    private Location portalBlock;
    private final Map<UUID, Long> portalCooldown = new HashMap<>();
    private boolean ready;

    PvpArena(KrzywyEvents plugin) {
        this.plugin = plugin;
        this.snapshotsFile = new File(plugin.getDataFolder(), "pvp-gracze.yml");
        this.winsFile = new File(plugin.getDataFolder(), "pvp-statystyki.yml");
        for (Mode mode : Mode.values()) queues.put(mode, new LinkedHashSet<>());
    }

    void enable() {
        readConfig();
        loadSnapshots();
        loadWins();
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::tickQueues, 20L, 20L);
    }

    void disable() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (snapshots.containsKey(player.getUniqueId())) restore(player);
        }
        saveSnapshots();
        saveWins();
    }

    boolean isBusy(UUID id) {
        return playerMatch.containsKey(id) || queues.values().stream().anyMatch(queue -> queue.contains(id));
    }

    boolean handleCommand(CommandSender sender, String[] args) {
        if (args.length == 0) {
            if (sender instanceof Player player) openMenu(player);
            else sender.sendMessage("Użycie: /event pvp <1v1|ffa|druzyny>");
            return true;
        }
        if (args[0].equalsIgnoreCase("pvp")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Arena PvP jest dostępna dla graczy w grze.");
                return true;
            }
            if (args.length == 1) {
                openMenu(player);
                return true;
            }
            Mode mode = mode(args[1]);
            if (mode == null) {
                player.sendMessage("Wybierz tryb: 1v1, ffa albo druzyny.");
                return true;
            }
            joinQueue(player, mode);
            return true;
        }
        if (args[0].equalsIgnoreCase("opusc")) {
            if (!(sender instanceof Player player)) return true;
            leave(player, "Opuszczasz kolejkę/arenę.");
            return true;
        }
        return false;
    }

    private void readConfig() {
        var cfg = plugin.getConfig();
        String worldName = cfg.getString("pvp.arena.world", "arena_pvp");
        arenaWorld = Bukkit.getWorld(worldName);
        if (arenaWorld == null) {
            File folder = new File(Bukkit.getWorldContainer(), worldName);
            if (folder.isDirectory()) {
                try { arenaWorld = Bukkit.createWorld(new WorldCreator(worldName)); }
                catch (RuntimeException ex) { plugin.getLogger().warning("Nie udało się załadować świata PvP: " + ex.getMessage()); }
            }
        }
        portalBlock = null;
        String portalWorld = cfg.getString("pvp.entry-portal.world", "");
        World portalTargetWorld = portalWorld.isBlank() ? null : Bukkit.getWorld(portalWorld);
        if (portalTargetWorld != null) portalBlock = new Location(portalTargetWorld,
            cfg.getInt("pvp.entry-portal.x"), cfg.getInt("pvp.entry-portal.y"), cfg.getInt("pvp.entry-portal.z"));
        spawns = new ArrayList<>();
        for (Map<?, ?> spawn : cfg.getMapList("pvp.arena.spawns")) {
            double x = number(spawn.get("x"), Double.NaN);
            double y = number(spawn.get("y"), Double.NaN);
            double z = number(spawn.get("z"), Double.NaN);
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z) || arenaWorld == null) continue;
            float yaw = (float) number(spawn.get("yaw"), 0);
            float pitch = (float) number(spawn.get("pitch"), 0);
            spawns.add(new Location(arenaWorld, x, y, z, yaw, pitch));
        }
        kit = new ArrayList<>();
        for (Map<?, ?> entry : cfg.getMapList("pvp.kit")) {
            Material material = Material.matchMaterial(Objects.toString(entry.get("item"), ""));
            if (material == null || !material.isItem() || material.isAir()) continue;
            int amount = (int) number(entry.get("amount"), 1);
            if (amount < 1 || amount > material.getMaxStackSize()) continue;
            kit.add(new ItemStack(material, amount));
        }
        queueSeconds = Math.max(5, Math.min(120, cfg.getInt("pvp.queue-seconds", 15)));
        winCoins = Math.max(0, cfg.getInt("pvp.reward-coins-win", 25));
        participationCoins = Math.max(0, cfg.getInt("pvp.reward-coins-participation", 5));
        firstWinCoins = Math.max(0, cfg.getInt("pvp.reward-coins-first-win", 50));
        tenWinsCoins = Math.max(0, cfg.getInt("pvp.reward-coins-10-wins", 100));
        ready = arenaWorld != null && spawns.size() >= 2;
        if (arenaWorld != null) arenaWorld.setPVP(true);
        if (!ready) plugin.getLogger().warning("Arena PvP nieaktywna: ustaw pvp.arena.world i co najmniej dwa spawny w konfiguracji. Tryb drużyn wymaga czterech spawnów.");
    }

    private double number(Object raw, double fallback) {
        return raw instanceof Number value ? value.doubleValue() : fallback;
    }

    private Mode mode(String raw) {
        return switch (raw.toLowerCase(Locale.ROOT)) {
            case "1v1", "duel", "pojedynek" -> Mode.DUEL;
            case "ffa", "free-for-all", "kazdy" -> Mode.FFA;
            case "druzyny", "teams", "team" -> Mode.TEAMS;
            default -> null;
        };
    }

    void openMenu(Player player) {
        Inventory menu = Bukkit.createInventory(null, 9, Component.text("Arena PvP", NamedTextColor.GOLD));
        setMenuItem(menu, 2, Material.IRON_SWORD, "1v1", "Domyślny tryb · kolejka pojedynków");
        setMenuItem(menu, 4, Material.DIAMOND_SWORD, "FFA", "Każdy na każdego");
        setMenuItem(menu, 6, Material.SHIELD, "Drużyny", "Dwie drużyny");
        player.openInventory(menu);
        player.sendMessage(ready ? "Wybierz format walki." : "Arena nie jest jeszcze skonfigurowana.");
    }

    private void setMenuItem(Inventory menu, int slot, Material material, String name, String lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(name, NamedTextColor.YELLOW));
        meta.lore(List.of(Component.text(lore, NamedTextColor.GRAY)));
        item.setItemMeta(meta);
        menu.setItem(slot, item);
    }

    @EventHandler public void onMenuClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)
            || !event.getView().title().equals(Component.text("Arena PvP", NamedTextColor.GOLD))) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != event.getView().getTopInventory()) return;
        Mode mode = switch (event.getRawSlot()) {
            case 2 -> Mode.DUEL;
            case 4 -> Mode.FFA;
            case 6 -> Mode.TEAMS;
            default -> null;
        };
        if (mode != null) {
            player.closeInventory();
            joinQueue(player, mode);
        }
    }

    private void joinQueue(Player player, Mode mode) {
        if (!ready) {
            player.sendMessage("Arena PvP nie jest jeszcze skonfigurowana.");
            return;
        }
        if (mode == Mode.TEAMS && spawns.size() < 4) {
            player.sendMessage("Tryb drużyn wymaga co najmniej czterech punktów odrodzenia na arenie.");
            return;
        }
        UUID id = player.getUniqueId();
        if (plugin.isParkourBusy(id)) {
            player.sendMessage("Najpierw opuść Parkour dnia.");
            return;
        }
        if (playerMatch.containsKey(id)) {
            player.sendMessage("Już walczysz. Użyj /event opusc, żeby się wycofać.");
            return;
        }
        for (var entry : queues.entrySet()) {
            if (entry.getValue().remove(id)) startsAt.remove(entry.getKey());
        }
        queues.get(mode).add(id);
        player.sendMessage("Dołączono do kolejki " + mode.label + " (" + queues.get(mode).size()
            + "/" + mode.minimum + "). /event opusc — wyjście.");
        tickQueues();
    }

    private void tickQueues() {
        long now = System.currentTimeMillis();
        for (Mode mode : Mode.values()) {
            LinkedHashSet<UUID> queue = queues.get(mode);
            queue.removeIf(id -> Bukkit.getPlayer(id) == null || playerMatch.containsKey(id));
            if (!active.isEmpty() || queue.size() < mode.minimum) {
                startsAt.remove(mode);
                continue;
            }
            long deadline = startsAt.computeIfAbsent(mode, ignored -> now + queueSeconds * 1000L);
            long seconds = Math.max(0, (deadline - now + 999) / 1000);
            if (seconds == 10 || seconds == 5 || seconds == 3 || seconds == 2 || seconds == 1) {
                queue.forEach(id -> {
                    Player player = Bukkit.getPlayer(id);
                    if (player != null) player.sendMessage("Start " + mode.label + " za " + seconds + " s.");
                });
            }
            if (now >= deadline) startMatch(mode);
        }
    }

    private void startMatch(Mode mode) {
        LinkedHashSet<UUID> queue = queues.get(mode);
        if (!active.isEmpty() || queue.size() < mode.minimum) return;
        Match match = new Match(mode);
        List<UUID> selected = new ArrayList<>(queue);
        int capacity = Math.min(selected.size(), spawns.size());
        if (mode == Mode.DUEL) capacity = Math.min(capacity, 2);
        if (mode == Mode.TEAMS) {
            capacity -= capacity % 2;
            if (capacity < 4) return;
        }
        if (capacity < mode.minimum) return;
        selected = new ArrayList<>(selected.subList(0, capacity));
        int index = 0;
        for (UUID id : selected) {
            Player player = Bukkit.getPlayer(id);
            if (player == null) continue;
            if (snapshots.containsKey(id)) restore(player);
            snapshot(player);
            match.alive.add(id);
            match.teams.put(id, mode == Mode.TEAMS ? index % 2 : 0);
            playerMatch.put(id, match);
            player.teleport(spawns.get(index % spawns.size()));
            player.setGameMode(GameMode.SURVIVAL);
            player.setHealth(player.getMaxHealth());
            player.setFoodLevel(20);
            player.setSaturation(20);
            player.setFireTicks(0);
            for (PotionEffect effect : player.getActivePotionEffects()) player.removePotionEffect(effect.getType());
            player.getInventory().clear();
            player.getInventory().setArmorContents(null);
            player.getInventory().setItemInOffHand(null);
            for (ItemStack item : kit) player.getInventory().addItem(item.clone());
            player.sendMessage(Component.text("Start! Tryb: " + mode.label, NamedTextColor.GOLD));
            if (mode == Mode.TEAMS)
                player.sendMessage("Twoja drużyna: " + (match.teams.get(id) == 0 ? "Czerwona" : "Niebieska") + ".");
            index++;
        }
        queue.removeAll(selected);
        startsAt.remove(mode);
        if (match.alive.size() < mode.minimum) {
            for (UUID id : match.alive) {
                Player player = Bukkit.getPlayer(id);
                if (player != null) restore(player);
                playerMatch.remove(id);
            }
            return;
        }
        active.put(mode, match);
        Bukkit.broadcast(Component.text("⚔ Arena PvP: startuje " + mode.label + "!", NamedTextColor.GOLD));
    }

    private void snapshot(Player player) {
        Snapshot state = new Snapshot();
        PlayerInventory inventory = player.getInventory();
        state.contents = inventory.getStorageContents();
        state.armor = inventory.getArmorContents();
        state.offhand = inventory.getItemInOffHand();
        state.exp = player.getExp();
        state.level = player.getLevel();
        state.totalExp = player.getTotalExperience();
        state.food = player.getFoodLevel();
        state.saturation = player.getSaturation();
        state.health = player.getHealth();
        state.gameMode = player.getGameMode();
        state.location = player.getLocation();
        snapshots.put(player.getUniqueId(), state);
        saveSnapshots();
    }

    private void restore(Player player) {
        Snapshot state = snapshots.remove(player.getUniqueId());
        if (state == null) return;
        player.getInventory().setStorageContents(cloneItems(state.contents));
        player.getInventory().setArmorContents(cloneItems(state.armor));
        player.getInventory().setItemInOffHand(state.offhand == null ? null : state.offhand.clone());
        player.setGameMode(state.gameMode == null ? GameMode.SURVIVAL : state.gameMode);
        player.setExp(Math.max(0, Math.min(1, state.exp)));
        player.setLevel(Math.max(0, state.level));
        player.setTotalExperience(Math.max(0, state.totalExp));
        player.setFoodLevel(Math.max(0, Math.min(20, state.food)));
        player.setSaturation(Math.max(0, Math.min(state.saturation, state.food)));
        player.setHealth(Math.max(1, Math.min(state.health, player.getMaxHealth())));
        saveSnapshots();
        if (state.location != null && state.location.getWorld() != null) player.teleport(state.location);
    }

    private ItemStack[] cloneItems(ItemStack[] items) {
        if (items == null) return new ItemStack[0];
        ItemStack[] result = new ItemStack[items.length];
        for (int i = 0; i < items.length; i++) result[i] = items[i] == null ? null : items[i].clone();
        return result;
    }

    @EventHandler(ignoreCancelled = true) public void onTeamDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim) || victim.getWorld() != arenaWorld) return;
        Player attacker = null;
        if (event.getDamager() instanceof Player player) attacker = player;
        else if (event.getDamager() instanceof Projectile projectile
            && projectile.getShooter() instanceof Player player) attacker = player;
        if (attacker == null) return;
        Match match = playerMatch.get(attacker.getUniqueId());
        if (match == null || match != playerMatch.get(victim.getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        if (match.mode == Mode.TEAMS
            && Objects.equals(match.teams.get(attacker.getUniqueId()), match.teams.get(victim.getUniqueId())))
            event.setCancelled(true);
    }

    @EventHandler public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        Match match = playerMatch.get(player.getUniqueId());
        if (match == null) return;
        event.getDrops().clear();
        event.setDroppedExp(0);
        event.setKeepInventory(true);
        deadPendingRespawn.add(player.getUniqueId());
    }

    @EventHandler public void onRespawn(PlayerRespawnEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        if (!deadPendingRespawn.contains(id)) return;
        Snapshot state = snapshots.get(id);
        if (state != null && state.location != null && state.location.getWorld() != null)
            event.setRespawnLocation(state.location);
        Bukkit.getScheduler().runTask(plugin, () -> eliminate(id, true));
    }

    private void eliminate(UUID id, boolean restoreOnline) {
        deadPendingRespawn.remove(id);
        Match match = playerMatch.remove(id);
        if (match == null) return;
        match.alive.remove(id);
        if (restoreOnline) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) restore(player);
        }
        checkWinner(match);
    }

    private void checkWinner(Match match) {
        if (match.mode == Mode.TEAMS) {
            Set<Integer> teamsAlive = new HashSet<>();
            for (UUID id : match.alive) teamsAlive.add(match.teams.getOrDefault(id, 0));
            if (teamsAlive.size() > 1) return;
        } else if (match.alive.size() > 1) return;
        active.remove(match.mode);
        List<UUID> winners = new ArrayList<>();
        if (!match.alive.isEmpty()) {
            int winnerTeam = match.teams.getOrDefault(match.alive.iterator().next(), 0);
            for (UUID id : match.teams.keySet())
                if (match.teams.getOrDefault(id, -1) == winnerTeam) winners.add(id);
        }
        for (UUID id : match.teams.keySet()) {
            Player player = Bukkit.getPlayer(id);
            playerMatch.remove(id);
            if (player != null) restore(player);
            if (winners.contains(id)) reward(id, match.id + ":win", winCoins);
            else reward(id, match.id + ":played", participationCoins);
        }
        if (winners.isEmpty()) Bukkit.broadcast(Component.text("⚔ Arena PvP: runda zakończona bez zwycięzcy."));
        else {
            for (UUID id : winners) {
                int totalWins = wins.merge(id, 1, Integer::sum);
                if (totalWins == 1) reward(id, match.id + ":achievement-first-win", firstWinCoins);
                if (totalWins == 10) reward(id, match.id + ":achievement-10-wins", tenWinsCoins);
                Player player = Bukkit.getPlayer(id);
                String name = player == null ? id.toString() : player.getName();
                Bukkit.broadcast(Component.text("⚔ Arena PvP: zwycięża " + name + "!"));
            }
            saveWins();
        }
    }

    private void reward(UUID player, String awardId, int amount) {
        if (amount <= 0) return;
        String command = "monety nagroda " + player + " " + amount + " pvp-" + awardId;
        if (!Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command))
            plugin.getLogger().warning("Nie udało się naliczyć monet za PvP graczowi " + player + ".");
    }

    private void leave(Player player, String message) {
        UUID id = player.getUniqueId();
        for (var entry : queues.entrySet()) {
            if (entry.getValue().remove(id)) startsAt.remove(entry.getKey());
        }
        if (playerMatch.containsKey(id)) eliminate(id, true);
        player.sendMessage(message);
    }

    @EventHandler public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        for (var entry : queues.entrySet()) {
            if (entry.getValue().remove(id)) startsAt.remove(entry.getKey());
        }
        if (playerMatch.containsKey(id)) eliminate(id, false);
    }

    @EventHandler public void onJoin(PlayerJoinEvent event) {
        Snapshot state = snapshots.get(event.getPlayer().getUniqueId());
        if (state != null) Bukkit.getScheduler().runTask(plugin, () -> restore(event.getPlayer()));
    }

    @EventHandler public void onMove(PlayerMoveEvent event) {
        if (event.getTo() == null) return;
        Player player = event.getPlayer();
        if (!playerMatch.containsKey(player.getUniqueId()) && portalBlock != null
            && event.getTo().getWorld() == portalBlock.getWorld()
            && event.getTo().getBlockX() == portalBlock.getBlockX()
            && event.getTo().getBlockY() == portalBlock.getBlockY()
            && event.getTo().getBlockZ() == portalBlock.getBlockZ()
            && (System.currentTimeMillis() - portalCooldown.getOrDefault(player.getUniqueId(), 0L)) > 2000) {
            portalCooldown.put(player.getUniqueId(), System.currentTimeMillis());
            plugin.openEventMenu(player);
        }
        if (!playerMatch.containsKey(player.getUniqueId())) return;
        if (event.getTo().getWorld() != arenaWorld) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("Podczas walki nie można opuszczać areny.");
        }
    }

    private void saveSnapshots() {
        YamlConfiguration data = new YamlConfiguration();
        snapshots.forEach((id, state) -> {
            String path = "gracze." + id;
            data.set(path + ".ekwipunek", state.contents == null ? List.of() : Arrays.asList(state.contents));
            data.set(path + ".zbroja", state.armor == null ? List.of() : Arrays.asList(state.armor));
            data.set(path + ".offhand", state.offhand);
            data.set(path + ".exp", state.exp);
            data.set(path + ".level", state.level);
            data.set(path + ".total-exp", state.totalExp);
            data.set(path + ".food", state.food);
            data.set(path + ".saturation", state.saturation);
            data.set(path + ".health", state.health);
            data.set(path + ".gamemode", state.gameMode == null ? GameMode.SURVIVAL.name() : state.gameMode.name());
            data.set(path + ".location", state.location);
        });
        write(data, snapshotsFile, "pvp-gracze.tmp");
    }

    private void loadSnapshots() {
        YamlConfiguration data = YamlConfiguration.loadConfiguration(snapshotsFile);
        ConfigurationSection players = data.getConfigurationSection("gracze");
        if (players == null) return;
        for (String raw : players.getKeys(false)) {
            try {
                UUID id = UUID.fromString(raw);
                ConfigurationSection cfg = players.getConfigurationSection(raw);
                if (cfg == null) continue;
                Snapshot state = new Snapshot();
                state.contents = readItems(cfg.getList("ekwipunek"));
                state.armor = readItems(cfg.getList("zbroja"));
                state.offhand = cfg.getItemStack("offhand");
                state.exp = (float) cfg.getDouble("exp");
                state.level = cfg.getInt("level");
                state.totalExp = cfg.getInt("total-exp");
                state.food = cfg.getInt("food", 20);
                state.saturation = (float) cfg.getDouble("saturation", 20);
                state.health = cfg.getDouble("health", 20);
                try { state.gameMode = GameMode.valueOf(cfg.getString("gamemode", "SURVIVAL")); }
                catch (IllegalArgumentException ex) { state.gameMode = GameMode.SURVIVAL; }
                state.location = cfg.getLocation("location");
                snapshots.put(id, state);
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("Pominięto błędny zapis EQ PvP: " + raw);
            }
        }
    }

    private ItemStack[] readItems(List<?> values) {
        if (values == null) return new ItemStack[0];
        ItemStack[] result = new ItemStack[values.size()];
        for (int i = 0; i < values.size(); i++)
            if (values.get(i) instanceof ItemStack item) result[i] = item;
        return result;
    }

    private void loadWins() {
        YamlConfiguration data = YamlConfiguration.loadConfiguration(winsFile);
        ConfigurationSection section = data.getConfigurationSection("wygrane");
        if (section == null) return;
        for (String raw : section.getKeys(false)) {
            try { wins.put(UUID.fromString(raw), section.getInt(raw)); }
            catch (IllegalArgumentException ignored) { }
        }
    }

    private void saveWins() {
        YamlConfiguration data = new YamlConfiguration();
        wins.forEach((id, value) -> data.set("wygrane." + id, value));
        write(data, winsFile, "pvp-statystyki.tmp");
    }

    private void write(YamlConfiguration data, File file, String tempName) {
        File temp = new File(plugin.getDataFolder(), tempName);
        try {
            plugin.getDataFolder().mkdirs();
            data.save(temp);
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) {
            plugin.getLogger().severe("Nie można zapisać " + file.getName() + ": " + ex.getMessage());
        }
    }
}
