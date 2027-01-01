package pl.krzywy.events;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;

final class ParkourEvent implements Listener {
    private record Step(int x, int y, int z, int rx, int rz, Material material) {
        boolean contains(Location point) {
            double xPos = point.getX(), zPos = point.getZ();
            return Math.abs(point.getY() - (y + 1)) < .06
                && xPos + .29 > x - rx && xPos - .29 < x + rx + 1
                && zPos + .29 > z - rz && zPos - .29 < z + rz + 1;
        }
    }

    private enum Theme {
        KORONY("Korony drzew", Material.MOSS_BLOCK, Material.OAK_PLANKS, Material.SPRUCE_LOG),
        WIEZE("Basztowe schody", Material.STONE_BRICKS, Material.POLISHED_ANDESITE, Material.CRACKED_STONE_BRICKS),
        MOSTY("Miedziane kładki", Material.CUT_COPPER, Material.DEEPSLATE_TILES, Material.WEATHERED_CUT_COPPER);

        final String title;
        final Material floor, accent, support;

        Theme(String title, Material floor, Material accent, Material support) {
            this.title = title;
            this.floor = floor;
            this.accent = accent;
            this.support = support;
        }
    }
    private static final class Snapshot {
        ItemStack[] contents;
        ItemStack[] armor;
        ItemStack offhand;
        GameMode gameMode;
        Location location;
        double health;
        int food;
        float exp;
        int level;
        int totalExp;
        float saturation;
        boolean allowFlight;
        boolean flying;
    }

    private final KrzywyEvents plugin;
    private final File stateFile;
    private final File playersFile;
    private final Map<UUID, Snapshot> snapshots = new HashMap<>();
    private final Set<UUID> players = new HashSet<>();
    private final Map<UUID, Integer> checkpoints = new HashMap<>();
    private final Set<String> claimed = new HashSet<>();
    private World world;
    private ZoneId zone = ZoneId.of("Europe/Warsaw");
    private String worldName;
    private long seed;
    private long cycle;
    private LocalDate rotationDate;
    private boolean clearedThisCycle;
    private boolean enabled;
    private int layoutVersion;
    private List<Step> steps = List.of();
    private static final int COURSE_Z = 96;
    private static final int CURRENT_LAYOUT = 4;

    ParkourEvent(KrzywyEvents plugin) {
        this.plugin = plugin;
        this.stateFile = new File(plugin.getDataFolder(), "parkour.yml");
        this.playersFile = new File(plugin.getDataFolder(), "parkour-gracze.yml");
    }

    void enable() {
        var cfg = plugin.getConfig();
        worldName = cfg.getString("parkour.world", "krzywy_parkour");
        try { zone = ZoneId.of(cfg.getString("parkour.timezone", "Europe/Warsaw")); }
        catch (RuntimeException ex) { zone = ZoneId.of("Europe/Warsaw"); }
        boolean folderExisted = new File(Bukkit.getWorldContainer(), worldName).isDirectory();
        world = Bukkit.getWorld(worldName);
        if (world == null) {
            try {
                world = Bukkit.createWorld(new WorldCreator(worldName).type(WorldType.FLAT).generateStructures(false));
            } catch (RuntimeException ex) {
                plugin.getLogger().warning("Nie udało się utworzyć świata parkour: " + ex.getMessage());
            }
        }
        if (world == null) {
            plugin.getLogger().warning("Parkour dnia wyłączony: nie udało się załadować świata " + worldName + ".");
            return;
        }
        world.setPVP(false);
        world.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, false);
        world.setTime(6000);
        world.setStorm(false);
        world.setThundering(false);
        world.setGameRule(GameRule.DO_MOB_SPAWNING, false);
        world.setGameRule(GameRule.DO_WEATHER_CYCLE, false);
        loadState();
        loadSnapshots();
        steps = makeCourse(seed, CURRENT_LAYOUT);
        if (!folderExisted || !stateFile.exists() || layoutVersion < CURRENT_LAYOUT) {
            if (folderExisted && stateFile.exists() && layoutVersion == 3) clearCourse(makeCourse(seed, 3));
            buildCourse(steps);
            world.save();
            layoutVersion = CURRENT_LAYOUT;
            saveState();
        }
        processRotation(LocalDate.now(zone));
        enabled = true;
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::detectLandings, 1L, 1L);
        plugin.getServer().getScheduler().runTaskTimer(plugin,
            () -> processRotation(LocalDate.now(zone)), 1200L, 1200L);
    }

    void disable() {
        for (Player player : Bukkit.getOnlinePlayers())
            if (snapshots.containsKey(player.getUniqueId())) restore(player);
        saveState();
    }

    boolean isEnabled() { return enabled; }
    boolean isParticipating(UUID id) { return players.contains(id); }

    boolean handleCommand(CommandSender sender, String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("parkour")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Parkour dnia jest dostępny dla graczy w grze.");
                return true;
            }
            enter(player);
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("opusc")
            && sender instanceof Player player && players.contains(player.getUniqueId())) {
            leave(player);
            return true;
        }
        return false;
    }

    boolean enter(Player player) {
        if (!enabled) {
            player.sendMessage("Parkour dnia nie jest jeszcze dostępny.");
            return false;
        }
        UUID id = player.getUniqueId();
        if (players.contains(id)) {
            player.sendMessage("Już jesteś na trasie. Użyj /event opusc, żeby wyjść.");
            return true;
        }
        if (plugin.isPvpBusy(id) || plugin.isClockBusy(id)) {
            player.sendMessage("Najpierw opuść kolejkę albo arenę PvP.");
            return false;
        }
        player.closeInventory();
        Snapshot state = snapshot(player);
        snapshots.put(id, state);
        saveSnapshots();
        players.add(id);
        checkpoints.put(id, -1);
        player.getInventory().clear();
        player.getInventory().setArmorContents(null);
        player.getInventory().setItemInOffHand(null);
        player.setGameMode(GameMode.ADVENTURE);
        player.setAllowFlight(false);
        player.setFlying(false);
        player.setExp(0);
        player.setLevel(0);
        player.setTotalExperience(0);
        player.setHealth(player.getMaxHealth());
        player.setFoodLevel(20);
        player.setSaturation(20);
        player.setFallDistance(0);
        player.teleport(startLocation());
        player.sendMessage(Component.text("Parkour dnia • " + theme(seed).title
            + " • Zaliczenie czterech kontrastowych checkpointów i złotej mety daje nagrodę. /event leave — wyjście."));
        return true;
    }

    boolean leave(Player player) {
        UUID id = player.getUniqueId();
        if (!players.remove(id)) return false;
        checkpoints.remove(id);
        restore(player);
        player.sendMessage("Opuszczasz Parkour dnia.");
        return true;
    }

    private Location startLocation() {
        return new Location(world, 0.5, 101, COURSE_Z + 0.5, -90, 0);
    }

    private Snapshot snapshot(Player player) {
        Snapshot state = new Snapshot();
        PlayerInventory inventory = player.getInventory();
        state.contents = inventory.getStorageContents();
        state.armor = inventory.getArmorContents();
        state.offhand = inventory.getItemInOffHand();
        state.gameMode = player.getGameMode();
        state.location = player.getLocation();
        state.health = player.getHealth();
        state.food = player.getFoodLevel();
        state.exp = player.getExp();
        state.level = player.getLevel();
        state.totalExp = player.getTotalExperience();
        state.saturation = player.getSaturation();
        state.allowFlight = player.getAllowFlight();
        state.flying = player.isFlying();
        return state;
    }

    private void restore(Player player) {
        Snapshot state = snapshots.remove(player.getUniqueId());
        if (state == null) return;
        player.getInventory().setStorageContents(cloneItems(state.contents));
        player.getInventory().setArmorContents(cloneItems(state.armor));
        player.getInventory().setItemInOffHand(state.offhand == null ? null : state.offhand.clone());
        player.setGameMode(state.gameMode == null ? GameMode.SURVIVAL : state.gameMode);
        player.setFoodLevel(Math.max(0, Math.min(20, state.food)));
        player.setSaturation(Math.max(0, Math.min(20, state.saturation)));
        player.setTotalExperience(Math.max(0, state.totalExp));
        player.setLevel(Math.max(0, state.level));
        player.setExp(Math.max(0, Math.min(1, state.exp)));
        player.setAllowFlight(state.allowFlight);
        if (state.allowFlight) player.setFlying(state.flying);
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

    private Theme theme(long routeSeed) {
        return Theme.values()[Math.floorMod(routeSeed, Theme.values().length)];
    }

    private List<Step> makeCourse(long routeSeed, int layout) {
        Theme style = theme(routeSeed);
        List<Step> course = new ArrayList<>();
        int x = 0, y = 100, z = COURSE_Z, previousRx = 4, previousRz = 4;
        int direction = (routeSeed & 1) == 0 ? 1 : -1;
        Random route = new Random(routeSeed);
        for (int i = 0; i < 20; i++) {
            boolean finish = i == 19;
            boolean checkpoint = (i + 1) % 4 == 0;
            int rise = switch (style) {
                case KORONY -> i % 6 == 2 ? 1 : i % 6 == 5 ? -1 : 0;
                case WIEZE -> i % 8 < 4 ? 1 : -1;
                case MOSTY -> i % 5 == 1 ? -1 : i % 5 == 4 ? 1 : 0;
            };
            int turn = switch (style) {
                case KORONY -> i % 8 < 4 ? 1 : -1;
                case WIEZE -> i % 4 == 1 ? 1 : i % 4 == 3 ? -1 : 0;
                case MOSTY -> i % 6 == 1 || i % 6 == 2 ? 2 : i % 6 >= 4 ? -2 : 0;
            };
            int rx = finish ? 2 : checkpoint ? 1 : switch (style) {
                case KORONY -> i % 3 == 0 ? 1 : 0;
                case WIEZE -> i % 2 == 0 ? 0 : 1;
                case MOSTY -> i % 3 == 0 ? 1 : 0;
            };
            int rz = finish ? 2 : checkpoint ? 1 : switch (style) {
                case KORONY -> i % 3 == 2 ? 1 : 0;
                case WIEZE -> i % 3 == 0 ? 1 : 0;
                case MOSTY -> i % 3 == 1 ? 2 : 0;
            };
            int gap = !finish && rise <= 0 && Math.abs(turn) <= 1 && route.nextInt(3) == 0 ? 2 : 1;
            if (layout >= 4) {
                // Keep narrow landings aligned for uphill jumps and limit diagonal jumps to one empty block.
                int lateralLimit = previousRz + rz + (rise > 0 ? 0 : 1);
                turn = Math.clamp(turn, -lateralLimit, lateralLimit);
            }
            x += previousRx + rx + gap + 1;
            y += rise;
            z += direction * turn;
            Material floor = finish ? Material.GOLD_BLOCK : checkpoint ? style.accent : style.floor;
            course.add(new Step(x, y, z, rx, rz, floor));
            previousRx = rx;
            previousRz = rz;
        }
        return course;
    }

    private void buildCourse(List<Step> course) {
        platform(0, 100, COURSE_Z, 4, 4, Material.POLISHED_BLACKSTONE);
        Material support = theme(seed).support;
        for (Step step : course) {
            platform(step.x, step.y, step.z, step.rx, step.rz, step.material);
            platform(step.x, step.y - 1, step.z, 0, 0, support);
        }
        world.setSpawnLocation(0, 101, COURSE_Z);
    }

    private void clearCourse(List<Step> course) {
        platform(0, 100, COURSE_Z, 4, 4, Material.AIR);
        for (Step step : course) {
            platform(step.x, step.y, step.z, step.rx, step.rz, Material.AIR);
            if (world.getBlockAt(step.x, step.y - 1, step.z).getType() == theme(seed).support)
                platform(step.x, step.y - 1, step.z, 0, 0, Material.AIR);
        }
    }

    private void platform(int centerX, int y, int centerZ, int rx, int rz, Material material) {
        for (int x = centerX - rx; x <= centerX + rx; x++)
            for (int z = centerZ - rz; z <= centerZ + rz; z++)
                world.getBlockAt(x, y, z).setType(material, false);
    }

    @EventHandler public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        if (!players.contains(id) || event.getTo() == null) return;
        Location to = event.getTo();
        if (to.getWorld() != world) {
            event.setCancelled(true);
            return;
        }
        if (to.getY() < 85) {
            recover(player, id);
            return;
        }
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.MONITOR, ignoreCancelled = true)
    public void onLandingMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        Location to = event.getTo();
        if (players.contains(id) && to != null && to.getWorld() == world && player.isOnGround()
            && !(event instanceof org.bukkit.event.player.PlayerTeleportEvent)) {
            advanceCheckpoint(player, id, to);
        }
    }

    private void detectLandings() {
        for (UUID id : new ArrayList<>(players)) {
            Player player = Bukkit.getPlayer(id);
            if (player == null || player.getWorld() != world || !player.isOnGround()) continue;
            advanceCheckpoint(player, id, player.getLocation());
        }
    }

    private void advanceCheckpoint(Player player, UUID id, Location location) {
        int next = checkpoints.getOrDefault(id, -1) + 4;
        if (next >= steps.size() || !steps.get(next).contains(location)) return;
        checkpoints.put(id, next);
        if (next == steps.size() - 1) {
            // Completing the route may teleport the player. Run after the current move event.
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (players.contains(id)) complete(player, id);
            });
        } else {
            player.sendMessage("Punkt kontrolny " + ((next + 1) / 4) + "/" + (steps.size() / 4 - 1) + ".");
        }
    }

    private void recover(Player player, UUID id) {
        int checkpoint = checkpoints.getOrDefault(id, -1);
        Location destination = checkpoint < 0 ? startLocation() : stepLocation(steps.get(checkpoint));
        player.setFallDistance(0);
        player.teleport(destination);
        player.sendMessage("Spadłeś — wracasz do punktu kontrolnego.");
    }

    private Location stepLocation(Step step) {
        return new Location(world, step.x + 0.5, step.y + 1, step.z + 0.5);
    }

    @EventHandler public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player && players.contains(player.getUniqueId()))
            event.setCancelled(true);
    }

    @EventHandler public void onDrop(PlayerDropItemEvent event) {
        if (players.contains(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player && players.contains(player.getUniqueId()))
            event.setCancelled(true);
    }

    @EventHandler public void onBreak(BlockBreakEvent event) {
        if (players.contains(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler public void onPlace(BlockPlaceEvent event) {
        if (players.contains(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    private void complete(Player player, UUID id) {
        clearedThisCycle = true;
        String claim = cycle + ":" + id;
        boolean newReward = claimed.add(claim);
        saveState();
        player.sendMessage("Ukończono Parkour dnia!");
        leave(player);
        if (newReward) giveReward(player);
        else player.sendMessage("Nagrodę za tę trasę już odebrałeś.");
    }

    private void giveReward(Player player) {
        List<Map<?, ?>> rewards = plugin.getConfig().getMapList("parkour.rewards");
        if (rewards.isEmpty()) {
            player.sendMessage("Brak skonfigurowanych nagród parkour.");
            return;
        }
        int total = 0;
        for (Map<?, ?> reward : rewards) total += Math.max(0, number(reward.get("weight"), 0));
        if (total <= 0) return;
        int roll = new Random().nextInt(total);
        Map<?, ?> selected = rewards.get(0);
        for (Map<?, ?> reward : rewards) {
            roll -= Math.max(0, number(reward.get("weight"), 0));
            if (roll < 0) { selected = reward; break; }
        }
        String type = Objects.toString(selected.get("type"), "").toLowerCase(Locale.ROOT);
        int amount = Math.max(1, Math.min(64, number(selected.get("amount"), 1)));
        switch (type) {
            case "coins" -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
                "monety nagroda " + player.getUniqueId() + " " + amount + " parkour-" + cycle + "-" + player.getUniqueId());
            case "lootbox" -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
                "lootbox daj " + player.getName() + " " + safeId(selected.get("id")) + " " + amount);
            case "krzywyitem" -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
                "krzywyitems give " + player.getName() + " " + safeId(selected.get("id")) + " " + amount);
            case "item" -> {
                Material material = Material.matchMaterial(Objects.toString(selected.get("item"), ""));
                if (material == null || !material.isItem() || material.isAir()) {
                    player.sendMessage("Nieprawidłowy item w puli parkour.");
                    return;
                }
                for (ItemStack extra : player.getInventory().addItem(new ItemStack(material, amount)).values())
                    player.getWorld().dropItem(player.getLocation(), extra,
                        drop -> drop.setOwner(player.getUniqueId()));
            }
            default -> player.sendMessage("Nieznany typ nagrody parkour: " + type);
        }
        player.sendMessage("Wylosowana nagroda: " + type + ".");
    }

    private String safeId(Object raw) {
        String id = Objects.toString(raw, "");
        return id.matches("[a-z0-9_-]+") ? id : "invalid";
    }

    private int number(Object raw, int fallback) {
        return raw instanceof Number value ? value.intValue() : fallback;
    }

    private void processRotation(LocalDate today) {
        if (rotationDate == null) rotationDate = today;
        if (!today.isAfter(rotationDate)) return;
        if (clearedThisCycle) {
            for (UUID id : new ArrayList<>(players)) {
                Player player = Bukkit.getPlayer(id);
                if (player != null) {
                    player.sendMessage("Nadszedł nowy dzień — kończymy poprzednią trasę.");
                    leave(player);
                }
            }
            clearCourse(steps);
            Theme previous = theme(seed);
            var random = new Random();
            do { seed = random.nextLong(); }
            while (theme(seed) == previous);
            cycle++;
            steps = makeCourse(seed, CURRENT_LAYOUT);
            buildCourse(steps);
            clearedThisCycle = false;
            plugin.getServer().broadcast(Component.text("🏁 Parkour dnia zmienił trasę!"));
        }
        rotationDate = today;
        saveState();
    }

    private void loadState() {
        YamlConfiguration data = YamlConfiguration.loadConfiguration(stateFile);
        if (!stateFile.exists()) {
            seed = new Random().nextLong();
            cycle = 1;
            rotationDate = LocalDate.now(zone);
            clearedThisCycle = false;
            return;
        }
        layoutVersion = data.getInt("layout-version", 1);
        seed = data.getLong("seed", new Random().nextLong());
        cycle = Math.max(1, data.getLong("cycle", 1));
        try { rotationDate = LocalDate.parse(data.getString("rotation-date")); }
        catch (RuntimeException ex) { rotationDate = LocalDate.now(zone); }
        clearedThisCycle = data.getBoolean("cleared-this-cycle", false);
        claimed.addAll(data.getStringList("claimed"));
    }

    private void saveState() {
        YamlConfiguration data = new YamlConfiguration();
        data.set("seed", seed);
        data.set("layout-version", layoutVersion);
        data.set("cycle", cycle);
        data.set("rotation-date", rotationDate == null ? LocalDate.now(zone).toString() : rotationDate.toString());
        data.set("cleared-this-cycle", clearedThisCycle);
        data.set("claimed", new ArrayList<>(claimed));
        write(data, stateFile, "parkour.tmp");
    }

    private void saveSnapshots() {
        YamlConfiguration data = new YamlConfiguration();
        snapshots.forEach((id, state) -> {
            String path = "players." + id;
            data.set(path + ".contents", state.contents == null ? List.of() : Arrays.asList(state.contents));
            data.set(path + ".armor", state.armor == null ? List.of() : Arrays.asList(state.armor));
            data.set(path + ".offhand", state.offhand);
            data.set(path + ".gamemode", state.gameMode == null ? GameMode.SURVIVAL.name() : state.gameMode.name());
            data.set(path + ".location", state.location);
            data.set(path + ".health", state.health);
            data.set(path + ".food", state.food);
            data.set(path + ".exp", state.exp);
            data.set(path + ".level", state.level);
            data.set(path + ".total-exp", state.totalExp);
            data.set(path + ".saturation", state.saturation);
            data.set(path + ".allow-flight", state.allowFlight);
            data.set(path + ".flying", state.flying);
        });
        write(data, playersFile, "parkour-players.tmp");
    }

    private void loadSnapshots() {
        YamlConfiguration data = YamlConfiguration.loadConfiguration(playersFile);
        ConfigurationSection section = data.getConfigurationSection("players");
        if (section == null) return;
        for (String raw : section.getKeys(false)) {
            try {
                UUID id = UUID.fromString(raw);
                ConfigurationSection cfg = section.getConfigurationSection(raw);
                if (cfg == null) continue;
                Snapshot state = new Snapshot();
                state.contents = readItems(cfg.getList("contents"));
                state.armor = readItems(cfg.getList("armor"));
                state.offhand = cfg.getItemStack("offhand");
                try { state.gameMode = GameMode.valueOf(cfg.getString("gamemode", "SURVIVAL")); }
                catch (IllegalArgumentException ex) { state.gameMode = GameMode.SURVIVAL; }
                state.location = cfg.getLocation("location");
                state.health = cfg.getDouble("health", 20);
                state.food = cfg.getInt("food", 20);
                state.exp = (float) cfg.getDouble("exp", 0);
                state.level = cfg.getInt("level", 0);
                state.totalExp = cfg.getInt("total-exp", 0);
                state.saturation = (float) cfg.getDouble("saturation", 20);
                state.allowFlight = cfg.getBoolean("allow-flight", false);
                state.flying = cfg.getBoolean("flying", false);
                snapshots.put(id, state);
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("Pominięto błędny zapis EQ parkour: " + raw);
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

    @EventHandler public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        if (players.remove(id)) {
            checkpoints.remove(id);
        }
        saveSnapshots();
        saveState();
    }

    @EventHandler public void onJoin(PlayerJoinEvent event) {
        Snapshot state = snapshots.get(event.getPlayer().getUniqueId());
        if (state != null) Bukkit.getScheduler().runTask(plugin, () -> restore(event.getPlayer()));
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
