package pl.krzywy.events;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

public final class KrzywyEvents extends JavaPlugin implements Listener {
    private record Reward(Material material, int min, int max, int weight) {}
    private record Pool(List<Reward> rewards, int min, int max) {}
    private record Area(World world, int x, int z, int radius) {}
    private record EventRun(String name, Area area, Pool pool, String policy, long end, long interval, long next) {
        EventRun withNext(long value) { return new EventRun(name, area, pool, policy, end, interval, value); }
    }
    private record Gift(Location location, long expires, boolean cleanupOnEnd) {}
    private static final Component EVENT_MENU_TITLE = Component.text("Wydarzenia KrzywegoMC", NamedTextColor.GOLD);
    private static final String USAGE =
        "/event start zrzuty czas:30m co:5m obszar:spawn prezent:usun nazwa:\"Prezenty Mikołaja\"";
    private final Map<String, Gift> gifts = new LinkedHashMap<>();
    private EventRun active;
    private NamespacedKey mark;
    private File stateFile;
    private PvpArena pvpArena;
    private ParkourEvent parkourEvent;

    @Override public void onEnable() {
        saveDefaultConfig();
        getConfig().options().copyDefaults(true);
        saveConfig();
        mark = new NamespacedKey(this, "gift");
        stateFile = new File(getDataFolder(), "skrzynki.yml");
        loadGifts();
        pvpArena = new PvpArena(this);
        pvpArena.enable();
        parkourEvent = new ParkourEvent(this);
        parkourEvent.enable();
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::tick, 20L, 20L);
    }

    @Override public void onDisable() {
        if (parkourEvent != null) parkourEvent.disable();
        if (pvpArena != null) pvpArena.disable();
        finish(false);
    }

    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> choices = new ArrayList<>();
        boolean admin = sender.hasPermission("krzywyevents.admin");
        if (command.getName().equals("serwerpomoc")) {
            if (args.length == 1) {
                choices.addAll(List.of("events", "lootboxes", "coins", "stats"));
                if (admin || sender.hasPermission("krzywycoins.admin") || sender.hasPermission("krzywyitems.give")
                    || sender.hasPermission("krzywylootboxes.give")) choices.add("admin");
            }
        } else if (args.length == 1) {
            choices.addAll(List.of("help", "lobby", "pvp", "watch", "parkour", "maze", "leave", "exit"));
            if (admin) choices.addAll(List.of("start", "status", "stop"));
        } else if (args.length == 2 && args[0].equalsIgnoreCase("pvp")) {
            choices.addAll(List.of("1v1", "ffa", "teams"));
        } else if (args.length == 2 && (matches(args[0], "maze", "labirynt") || matches(args[0], "watch", "ogladaj"))) {
            choices.addAll(List.of("1", "2", "3"));
        } else if (args.length >= 2 && args[0].equalsIgnoreCase("start") && admin) {
            if (args.length == 2) {
                choices.addAll(List.of("random", "drops"));
                var presets = getConfig().getConfigurationSection("presets");
                if (presets != null) choices.addAll(presets.getKeys(false));
            } else if (matches(args[1], "drops", "zrzuty")) {
                String current = args[args.length - 1];
                for (int i = 2; i < args.length - 1; i++)
                    if (args[i].startsWith("name:") || args[i].startsWith("nazwa:")) return List.of();
                if (current.startsWith("area:") || current.startsWith("loot:")) {
                    boolean area = current.startsWith("area:");
                    var section = getConfig().getConfigurationSection(area ? "areas" : "pools");
                    if (section != null) section.getKeys(false).forEach(id -> choices.add((area ? "area:" : "loot:") + id));
                } else {
                    choices.addAll(List.of("duration:30m", "interval:5m", "area:spawn", "loot:domyslny",
                        "chest:remove", "chest:keep", "chest:10m", "name:"));
                }
            }
        }

        String prefix = args.length == 0 ? "" : args[args.length - 1].toLowerCase(java.util.Locale.ROOT);
        return choices.stream().filter(value -> value.toLowerCase(java.util.Locale.ROOT).startsWith(prefix)).toList();
    }

    private boolean matches(String value, String first, String second) {
        return value.equalsIgnoreCase(first) || value.equalsIgnoreCase(second);
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        args = args.clone();
        if (args.length > 0) args[0] = switch (args[0].toLowerCase(java.util.Locale.ROOT)) {
            case "help" -> "pomoc";
            case "watch" -> "ogladaj";
            case "maze" -> "labirynt";
            case "leave" -> "opusc";
            case "exit" -> "wyjdz";
            default -> args[0];
        };
        if (command.getName().equals("serwerpomoc")) {
            ServerHelp.send(sender, args.length == 0 ? "" : args[0]);
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("pomoc")) {
            ServerHelp.send(sender, "eventy");
            return true;
        }
        if (args.length == 0 && sender instanceof Player player) {
            openEventMenu(player);
            return true;
        }
        if (parkourEvent != null && parkourEvent.handleCommand(sender, args)) return true;
        if (pvpArena != null && pvpArena.handleCommand(sender, args)) return true;
        if (!sender.hasPermission("krzywyevents.admin")) return true;
        try {
            if (args.length == 1 && args[0].equalsIgnoreCase("stop")) {
                if (active == null) sender.sendMessage("Żaden event nie trwa.");
                else finish(true);
            } else if (args.length == 1 && args[0].equalsIgnoreCase("status")) {
                sender.sendMessage(active == null ? "Żaden event nie trwa."
                    : active.name + " — pozostało " + Math.max(0, (active.end - System.currentTimeMillis() + 999) / 1000) + " s.");
            } else if (args.length == 2 && args[0].equalsIgnoreCase("start")
                && !matches(args[1], "drops", "zrzuty")) {
                reloadConfig();
                String id = args[1].toLowerCase(Locale.ROOT);
                if (matches(id, "random", "losowy")) {
                    var presets = getConfig().getConfigurationSection("presets");
                    if (presets == null || presets.getKeys(false).isEmpty())
                        throw new IllegalArgumentException("Brak scenariuszy do losowania.");
                    var ids = List.copyOf(presets.getKeys(false));
                    id = ids.get(ThreadLocalRandom.current().nextInt(ids.size()));
                }
                var preset = section("presets", id);
                Map<String, String> options = new HashMap<>();
                for (String key : preset.getKeys(false)) options.put(key, preset.getString(key));
                start(options);
            } else if (args.length >= 2 && args[0].equalsIgnoreCase("start") && matches(args[1], "drops", "zrzuty")) {
                start(parse(String.join(" ", Arrays.copyOfRange(args, 2, args.length))));
            } else {
                sender.sendMessage("── KrzywyEvents ──");
                sender.sendMessage("/event start <scenariusz> — uruchamia gotowy event");
                sender.sendMessage("/event start losowy — losuje scenariusz");
                var presets = getConfig().getConfigurationSection("presets");
                if (presets != null) presets.getKeys(false).forEach(id ->
                    sender.sendMessage("  " + id + " — " + presets.getString(id + ".nazwa", id)));
                sender.sendMessage("/event status — czas do końca | /event stop — zakończ");
                sender.sendMessage("Własny zrzut:");
                sender.sendMessage("/event start zrzuty czas:30m co:5m obszar:spawn");
                sender.sendMessage("Dopisz lup:<pula>, prezent:<opcja> i na końcu nazwa:<tekst>.");
                sender.sendMessage("prezent:usun | prezent:zostaw | prezent:10m");
            }
        } catch (IllegalArgumentException ex) {
            sender.sendMessage("KrzywyEvents: " + ex.getMessage());
        }
        return true;
    }

    @EventHandler(ignoreCancelled = true)
    public void onEventCommand(org.bukkit.event.player.PlayerCommandPreprocessEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        if (!isParkourBusy(id) && (pvpArena == null || !pvpArena.isFighting(id))) return;
        String line = event.getMessage().substring(1).toLowerCase(Locale.ROOT);
        String label = line.split("\\s+", 2)[0];
        String root = label.substring(label.lastIndexOf(':') + 1);
        if (Set.of("sklep", "shop", "plecak", "backpack", "schowek", "storage", "lootbox", "lootboxy").contains(root)) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("Najpierw opuść rozgrywkę przez /event opusc.");
        }
    }

    void enterParkour(Player player) {
        if (parkourEvent != null) parkourEvent.enter(player);
    }

    boolean isPvpBusy(UUID id) { return pvpArena != null && pvpArena.isBusy(id); }
    boolean isParkourBusy(UUID id) { return parkourEvent != null && parkourEvent.isParticipating(id); }

    void openEventMenu(Player player) {
        Inventory menu = Bukkit.createInventory(null, 9, EVENT_MENU_TITLE);
        menu.setItem(1, menuItem(Material.NETHER_STAR, "Lobby eventowe", "Przejdź do lobby PvP i parkouru"));
        menu.setItem(3, menuItem(Material.DIAMOND_SWORD, "Arena PvP", "Wybierz 1v1, FFA albo drużyny"));
        menu.setItem(5, menuItem(Material.FEATHER, "Parkour dnia", "Trasa zmienia się po dniu z ukończeniem"));
        menu.setItem(7, menuItem(Material.COMPASS, "Labirynt", "Trzy mapy i trzy zakończenia na każdej"));
        player.openInventory(menu);
    }

    private ItemStack menuItem(Material material, String name, String lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(name, NamedTextColor.YELLOW));
        meta.lore(List.of(Component.text(lore, NamedTextColor.GRAY)));
        item.setItemMeta(meta);
        return item;
    }

    @EventHandler public void onEventMenuClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player) || !event.getView().title().equals(EVENT_MENU_TITLE)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != event.getView().getTopInventory()) return;
        if (event.getRawSlot() == 1 && pvpArena != null) {
            player.closeInventory();
            pvpArena.enterLobby(player);
        } else if (event.getRawSlot() == 3 && pvpArena != null) {
            player.closeInventory();
            pvpArena.openMenu(player);
        } else if (event.getRawSlot() == 5 && parkourEvent != null) {
            player.closeInventory();
            parkourEvent.enter(player);
        } else if (event.getRawSlot() == 7) {
            player.closeInventory();
            player.performCommand("event labirynt");
        }
    }

    private Map<String, String> parse(String input) {
        var matcher = java.util.regex.Pattern.compile("(?:^|\\s+)(czas|co|obszar|prezent|lup|nazwa|duration|interval|area|chest|loot|name):").matcher(input);
        Map<String, String> options = new HashMap<>();
        String key = null;
        int from = 0;
        while (matcher.find()) {
            if (key == null && matcher.start() != 0) throw new IllegalArgumentException(USAGE);
            if (key != null && options.putIfAbsent(key, input.substring(from, matcher.start()).strip()) != null)
                throw new IllegalArgumentException("Powtórzony parametr " + key);
            key = switch (matcher.group(1)) {
                case "duration" -> "czas";
                case "interval" -> "co";
                case "area" -> "obszar";
                case "chest" -> "prezent";
                case "loot" -> "lup";
                case "name" -> "nazwa";
                default -> matcher.group(1);
            };
            from = matcher.end();
            // The name is free text and, when present, ends the command.
            if (key.equals("nazwa")) break;
        }
        if (key != null && options.putIfAbsent(key, input.substring(from).strip()) != null)
            throw new IllegalArgumentException("Powtórzony parametr " + key);
        options.computeIfPresent("prezent", (keyName, value) -> switch (value) {
            case "remove" -> "usun";
            case "keep" -> "zostaw";
            default -> value;
        });
        return options;
    }

    private long duration(String raw) {
        if (!raw.matches("[1-9][0-9]{0,4}[smh]"))
            throw new IllegalArgumentException("Użyj czasu np. 20s, 5m lub 1h.");
        long seconds = Integer.parseInt(raw.substring(0, raw.length() - 1)) * switch (raw.charAt(raw.length() - 1)) {
            case 'h' -> 3600L;
            case 'm' -> 60L;
            default -> 1L;
        };
        if (seconds > 86400) throw new IllegalArgumentException("Maksymalny czas to 24 h.");
        return seconds * 1000;
    }

    private void start(Map<String, String> options) {
        if (active != null) throw new IllegalArgumentException("Event już trwa. Użyj /event stop.");
        reloadConfig();
        long length = duration(options.getOrDefault("czas", "30m"));
        long interval = duration(options.getOrDefault("co", "5m"));
        String policy = options.getOrDefault("prezent", "usun");
        if (!policy.equals("usun") && !policy.equals("zostaw")) duration(policy);
        String name = options.getOrDefault("nazwa", "Zrzuty");
        if (name.length() >= 2 && name.startsWith("\"") && name.endsWith("\""))
            name = name.substring(1, name.length() - 1).strip();
        if (name.isBlank() || name.length() > 80) throw new IllegalArgumentException("Nazwa musi mieć od 1 do 80 znaków.");
        Area area = area(options.getOrDefault("obszar", "spawn"));
        Pool pool = pool(options.getOrDefault("lup", "domyslny"));
        claimCheck();
        long now = System.currentTimeMillis();
        active = new EventRun(name, area, pool, policy, now + length, interval, now);
        Bukkit.broadcast(Component.text("🎁 " + name + " — event wystartował!"));
        tick();
    }

    private ConfigurationSection section(String prefix, String id) {
        if (!id.matches("[A-Za-z0-9_-]+")) throw new IllegalArgumentException("Nieprawidłowe ID: " + id);
        var section = getConfig().getConfigurationSection(prefix + "." + id);
        if (section == null) throw new IllegalArgumentException("Brak konfiguracji " + prefix + "." + id);
        return section;
    }

    private Area area(String id) {
        var cfg = section("areas", id);
        String worldName = cfg.getString("world", "");
        World world = worldName.isBlank() ? Bukkit.getWorlds().get(0) : Bukkit.getWorld(worldName);
        if (world == null) throw new IllegalArgumentException("Nieznany świat: " + worldName);
        int radius = cfg.getInt("radius", 300);
        if (radius < 1 || radius > 10000) throw new IllegalArgumentException("Promień musi być w zakresie 1–10000.");
        Location spawn = world.getSpawnLocation();
        int x = cfg.getInt("x", spawn.getBlockX());
        int z = cfg.getInt("z", spawn.getBlockZ());
        if (Math.abs((long) x) > 30_000_000 || Math.abs((long) z) > 30_000_000)
            throw new IllegalArgumentException("Środek obszaru jest poza światem.");
        return new Area(world, x, z, radius);
    }

    private Pool pool(String id) {
        var cfg = section("pools", id);
        List<Reward> rewards = new ArrayList<>();
        Set<Material> seen = EnumSet.noneOf(Material.class);
        for (var entry : cfg.getMapList("items")) {
            Material material = Material.matchMaterial(Objects.toString(entry.get("item"), ""));
            if (material == null || !material.isItem() || material.isAir() || !seen.add(material))
                throw new IllegalArgumentException("Niepoprawny lub powtórzony przedmiot: " + entry.get("item"));
            int min = integer(entry.get("min"), 1, material.getMaxStackSize());
            int max = integer(entry.get("max"), min, material.getMaxStackSize());
            int weight = integer(entry.get("weight"), 1, 100000);
            rewards.add(new Reward(material, min, max, weight));
        }
        int min = integer(cfg.get("min-rolls"), 1, 27);
        int max = integer(cfg.get("max-rolls"), min, Math.min(27, rewards.size()));
        return new Pool(rewards, min, max);
    }

    private int integer(Object value, int min, int max) {
        if (value instanceof Integer n && n >= min && n <= max) return n;
        throw new IllegalArgumentException("Oczekiwano liczby całkowitej od " + min + " do " + max + ", jest: " + value);
    }

    private Predicate<Location> claimCheck() {
        var gp = Bukkit.getPluginManager().getPlugin("GriefPrevention");
        if (gp == null) return location -> false;
        if (!gp.isEnabled()) throw new IllegalArgumentException("GriefPrevention jest wyłączony.");
        try {
            Object store = gp.getClass().getField("dataStore").get(gp);
            for (Method method : store.getClass().getMethods()) {
                var types = method.getParameterTypes();
                if (!method.getName().equals("getClaimAt") || types.length < 3 || types.length > 4
                    || types[0] != Location.class || types[1] != boolean.class) continue;
                if (types.length == 4 && types[2] != boolean.class) continue;
                return location -> {
                    try {
                        return (types.length == 4 ? method.invoke(store, location, true, true, null)
                            : method.invoke(store, location, true, null)) != null;
                    } catch (ReflectiveOperationException ex) {
                        throw new IllegalArgumentException("Nie można sprawdzić działek GriefPrevention.", ex);
                    }
                };
            }
        } catch (ReflectiveOperationException | NullPointerException ex) {
            throw new IllegalArgumentException("Nie można odczytać działek GriefPrevention.", ex);
        }
        throw new IllegalArgumentException("Nieobsługiwana wersja API GriefPrevention.");
    }

    private void tick() {
        long now = System.currentTimeMillis();
        if (active != null && now >= active.end) finish(true);
        var snapshot = new ArrayList<>(gifts.entrySet());
        for (var entry : snapshot) {
            Gift gift = entry.getValue();
            Location location = gift.location;
            World world = location.getWorld();
            if (world == null) continue;
            boolean expired = now >= gift.expires;
            if (!expired && !world.isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)) continue;
            Chest chest = chest(gift, entry.getKey());
            if (expired || chest == null || (gift.cleanupOnEnd && chest.getBlockInventory().isEmpty())) {
                removeGift(entry.getKey(), gift, chest);
            }
        }
        if (active == null || now < active.next) return;
        EventRun run = active;
        active = run.withNext(now + run.interval);
        if (Bukkit.getOnlinePlayers().isEmpty()) return;
        try {
            Block target = findSpot(run.area, claimCheck());
            if (target == null) {
                getLogger().info("Pominięto zrzut: brak wolnego miejsca w załadowanych chunkach.");
                return;
            }
            place(run, target, now);
        } catch (IllegalArgumentException ex) {
            getLogger().warning(ex.getMessage());
            finish(true);
        }
    }

    private Block findSpot(Area area, Predicate<Location> claimed) {
        var chunkCandidates = Arrays.asList(area.world.getLoadedChunks());
        Collections.shuffle(chunkCandidates);
        var random = ThreadLocalRandom.current();
        for (Chunk chunk : chunkCandidates) {
            int minX = Math.max(chunk.getX() << 4, area.x - area.radius);
            int minZ = Math.max(chunk.getZ() << 4, area.z - area.radius);
            int maxX = Math.min((chunk.getX() << 4) + 15, area.x + area.radius);
            int maxZ = Math.min((chunk.getZ() << 4) + 15, area.z + area.radius);
            if (minX > maxX || minZ > maxZ) continue;
            for (int attempt = 0; attempt < 4; attempt++) {
                int x = random.nextInt(minX, maxX + 1);
                int z = random.nextInt(minZ, maxZ + 1);
                Block ground = area.world.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
                if (!ground.getType().isSolid() || ground.getY() >= area.world.getMaxHeight() - 2
                    || Tag.LEAVES.isTagged(ground.getType()) || ground.getType() == Material.BEDROCK
                    || ground.getType() == Material.MAGMA_BLOCK) continue;
                Block target = ground.getRelative(0, 1, 0);
                if (!target.getType().isAir() || !target.getRelative(0, 1, 0).getType().isAir()
                    || !area.world.getWorldBorder().isInside(target.getLocation()) || claimed.test(target.getLocation())
                    || hasNeighborChest(target)) continue;
                return target;
            }
        }
        return null;
    }

    private boolean hasNeighborChest(Block target) {
        for (var face : List.of(org.bukkit.block.BlockFace.NORTH, org.bukkit.block.BlockFace.SOUTH,
            org.bukkit.block.BlockFace.EAST, org.bukkit.block.BlockFace.WEST)) {
            Block neighbor = target.getRelative(face);
            if (!neighbor.getWorld().isChunkLoaded(neighbor.getX() >> 4, neighbor.getZ() >> 4)
                || neighbor.getType() == Material.CHEST) return true;
        }
        return false;
    }

    private void place(EventRun run, Block target, long now) {
        String id = UUID.randomUUID().toString();
        boolean cleanOnEnd = run.policy.equals("usun");
        boolean keep = run.policy.equals("zostaw");
        long expiry = keep || cleanOnEnd ? Long.MAX_VALUE : now + duration(run.policy);
        if (!keep) {
            gifts.put(id, new Gift(target.getLocation(), expiry, cleanOnEnd));
            if (!saveGifts()) {
                gifts.remove(id);
                return;
            }
        }
        target.setType(Material.CHEST, false);
        Chest chest = (Chest) target.getState();
        chest.customName(Component.text(run.name));
        if (!keep) chest.getPersistentDataContainer().set(mark, PersistentDataType.STRING, id);
        chest.update(false, false);
        var inventory = chest.getBlockInventory();
        var random = ThreadLocalRandom.current();
        var available = new ArrayList<>(run.pool.rewards);
        int rolls = random.nextInt(run.pool.min, run.pool.max + 1);
        for (int slot = 0; slot < rolls; slot++) {
            int pick = random.nextInt(available.stream().mapToInt(Reward::weight).sum());
            int index = 0;
            while (pick >= available.get(index).weight) pick -= available.get(index++).weight;
            Reward reward = available.remove(index);
            inventory.setItem(slot, new ItemStack(reward.material, random.nextInt(reward.min, reward.max + 1)));
        }
        Bukkit.broadcast(Component.text("🎁 " + run.name + " — " + run.area.world.getName() + " | X "
            + target.getX() + ", Y " + target.getY() + ", Z " + target.getZ()));
    }

    private Chest chest(Gift gift, String id) {
        return gift.location.getBlock().getState() instanceof Chest chest
            && id.equals(chest.getPersistentDataContainer().get(mark, PersistentDataType.STRING)) ? chest : null;
    }

    private void removeGift(String id, Gift gift, Chest chest) {
        if (chest != null) {
            var inventory = chest.getBlockInventory();
            for (var viewer : List.copyOf(inventory.getViewers())) viewer.closeInventory();
            inventory.clear();
            gift.location.getBlock().setType(Material.AIR, false);
        }
        gifts.remove(id);
        saveGifts();
    }

    private void finish(boolean announce) {
        if (active == null) return;
        String name = active.name;
        active = null;
        for (var entry : new ArrayList<>(gifts.entrySet())) {
            Gift gift = entry.getValue();
            if (gift.cleanupOnEnd && gift.location.getWorld() != null)
                removeGift(entry.getKey(), gift, chest(gift, entry.getKey()));
        }
        if (announce) Bukkit.broadcast(Component.text("🎁 " + name + " — koniec zrzutów."));
    }

    private boolean tracked(Block block) {
        return block.getType() == Material.CHEST && block.getState() instanceof Chest chest
            && chest.getPersistentDataContainer().has(mark, PersistentDataType.STRING);
    }

    @EventHandler(ignoreCancelled = true) public void onBreak(BlockBreakEvent event) {
        if (tracked(event.getBlock())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true) public void onPlace(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        if (block.getType() != Material.CHEST) return;
        for (var face : List.of(org.bukkit.block.BlockFace.NORTH, org.bukkit.block.BlockFace.SOUTH,
            org.bukkit.block.BlockFace.EAST, org.bukkit.block.BlockFace.WEST)) {
            if (tracked(block.getRelative(face))) event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true) public void onExplosion(EntityExplodeEvent event) {
        event.blockList().removeIf(this::tracked);
    }

    @EventHandler(ignoreCancelled = true) public void onBlockExplosion(BlockExplodeEvent event) {
        event.blockList().removeIf(this::tracked);
    }

    @EventHandler(ignoreCancelled = true) public void onMove(InventoryMoveItemEvent event) {
        if (event.getSource().getHolder() instanceof Chest chest && tracked(chest.getBlock()))
            event.setCancelled(true);
        if (event.getDestination().getHolder() instanceof Chest chest && tracked(chest.getBlock()))
            event.setCancelled(true);
    }

    private void loadGifts() {
        var state = YamlConfiguration.loadConfiguration(stateFile);
        for (String id : state.getKeys(false)) {
            Location location = state.getLocation(id + ".location");
            if (location != null) gifts.put(id, new Gift(location, state.getLong(id + ".expires"),
                state.getBoolean(id + ".cleanup-on-end")));
        }
        for (var entry : new ArrayList<>(gifts.entrySet())) {
            Gift gift = entry.getValue();
            if (gift.cleanupOnEnd && gift.location.getWorld() != null)
                removeGift(entry.getKey(), gift, chest(gift, entry.getKey()));
        }
    }

    private boolean saveGifts() {
        var state = new YamlConfiguration();
        gifts.forEach((id, gift) -> {
            state.set(id + ".location", gift.location);
            state.set(id + ".expires", gift.expires);
            state.set(id + ".cleanup-on-end", gift.cleanupOnEnd);
        });
        try {
            File temp = new File(getDataFolder(), "skrzynki.tmp");
            state.save(temp);
            java.nio.file.Files.move(temp.toPath(), stateFile.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException ex) {
            getLogger().warning("Nie można zapisać skrzynek: " + ex.getMessage());
            return false;
        }
    }
}
