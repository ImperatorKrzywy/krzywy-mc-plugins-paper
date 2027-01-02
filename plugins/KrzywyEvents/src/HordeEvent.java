package pl.krzywy.events;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;
import org.bukkit.util.Vector;

final class HordeEvent implements Listener {
    private static final NamespacedKey FLORIDA = java.util.Objects.requireNonNull(NamespacedKey.fromString("krzywyitems:florida_aktywna"));
    private static final int FLOOR = EventWorld.FLOOR;
    private static final int CENTER_X = 1024;
    private static final int RADIUS = 20;
    private static final int TRAINING_ARENAS = 4;
    private static final int MAX_FIGHTERS = 12;
    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");
    private static final EntityType[] EARLY = {EntityType.ZOMBIE, EntityType.HUSK, EntityType.SPIDER};
    private static final EntityType[] MID = {EntityType.ZOMBIE, EntityType.SKELETON, EntityType.SPIDER, EntityType.STRAY};
    private static final EntityType[] LATE = {EntityType.HUSK, EntityType.SKELETON, EntityType.VINDICATOR, EntityType.STRAY};

    private enum Mode {
        NORMAL("Normalna", 15, 8, 1, 1.0), HARD("Trudna", 15, 6, 2, 1.3),
        NIGHTMARE("Koszmar", 15, 4, 3, 1.65), TRAIN("Trening", 5, 12, 0, .85);
        final String label;
        final int waves, breakSeconds, multiplier;
        final double health;
        Mode(String label, int waves, int breakSeconds, int multiplier, double health) {
            this.label = label;
            this.waves = waves;
            this.breakSeconds = breakSeconds;
            this.multiplier = multiplier;
            this.health = health;
        }
    }

    private static final class Fighter {
        int completed, kills, assists, score;
        boolean alive = true;
        boolean receivingRespawn;
        boolean rewardQueued;
    }

    private enum Boss { RECRUIT, CAPTAIN, MATRON, COMMANDER, MOUNT }

    private record Minion(Mob mob, int points, Boss boss, Map<UUID, Double> contributions) {}
    private record Telegraph(Boss boss, UUID mob, Location target, Vector direction) {}

    private static final class Round {
        final UUID id = UUID.randomUUID();
        final Mode mode;
        final int arena;
        final Map<UUID, Fighter> fighters = new LinkedHashMap<>();
        final Map<UUID, Minion> mobs = new HashMap<>();
        final Map<Location, Long> webs = new HashMap<>();
        final BossBar bar;
        int wave;
        long nextWave;
        long timeout;
        long bossAction;
        Telegraph telegraph;
        boolean finishing;

        Round(Mode mode, int arena) {
            this.mode = mode;
            this.arena = arena;
            bar = Bukkit.createBossBar(mode.label, BarColor.RED, BarStyle.SOLID);
        }
    }

    private final KrzywyEvents plugin;
    private final HordeState state;
    private final NamespacedKey arenaMob;
    private final NamespacedKey builtArena;
    private final Map<Integer, Round> rounds = new HashMap<>();
    private final Map<UUID, Round> players = new HashMap<>();
    private final Map<UUID, Round> mobs = new HashMap<>();
    private final java.util.Set<UUID> signups = new java.util.LinkedHashSet<>();
    private Mode announced;
    private long clock;

    HordeEvent(KrzywyEvents plugin) {
        this.plugin = plugin;
        state = new HordeState(plugin);
        arenaMob = new NamespacedKey(plugin, "horde_mob");
        builtArena = new NamespacedKey(plugin, "horde_layout");
    }

    void enable() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 5L, 5L);
    }

    void disable() {
        for (Round round : List.copyOf(rounds.values())) conclude(round, false);
        for (Player player : Bukkit.getOnlinePlayers()) state.restore(player);
    }

    boolean busy(UUID id) { return players.containsKey(id); }
    boolean accepting() { return announced != null; }

    List<String> suggest(CommandSender sender, String[] args) {
        if (args.length == 2) {
            if (sender.hasPermission("krzywyevents.admin"))
                return List.of("join", "train", "watch", "status", "open", "start", "stop");
            return List.of("join", "train", "watch", "status");
        }
        if (args.length == 3 && args[1].equalsIgnoreCase("open") && sender.hasPermission("krzywyevents.admin"))
            return List.of("normal", "hard", "nightmare");
        return List.of();
    }

    void command(CommandSender sender, String[] args) {
        try {
            String action = args.length < 2 ? "status" : args[1].toLowerCase(Locale.ROOT);
            switch (action) {
                case "open" -> {
                    admin(sender);
                    if (announced != null || rounds.containsKey(0)) throw new IllegalArgumentException("Szturm Hordy jest już otwarty.");
                    announced = switch (args.length == 3 ? args[2].toLowerCase(Locale.ROOT) : "normal") {
                        case "normal" -> Mode.NORMAL;
                        case "hard" -> Mode.HARD;
                        case "nightmare" -> Mode.NIGHTMARE;
                        default -> throw new IllegalArgumentException("/event horde open <normal|hard|nightmare>");
                    };
                    Bukkit.broadcastMessage("Szturm Hordy • " + announced.label + " • zapisy przez /event horde join.");
                }
                case "start" -> { admin(sender); start(); }
                case "stop" -> {
                    admin(sender);
                    announced = null;
                    signups.clear();
                    Round round = rounds.get(0);
                    if (round != null) conclude(round, true);
                    sender.sendMessage("Zakończono Szturm Hordy.");
                }
                case "join" -> {
                    Player player = player(sender);
                    if (announced == null) throw new IllegalArgumentException("Zapisy do Szturmu są zamknięte.");
                    checkAvailable(player);
                    if (signups.size() >= MAX_FIGHTERS && !signups.contains(player.getUniqueId()))
                        throw new IllegalArgumentException("Zapisy są pełne.");
                    signups.add(player.getUniqueId());
                    sender.sendMessage("Zapisano do Szturmu. Admin rozpocznie rundę.");
                }
                case "train" -> train(player(sender));
                case "watch" -> {
                    Player player = player(sender);
                    checkAvailable(player);
                    Round round = rounds.get(0);
                    if (round == null || round.finishing) throw new IllegalArgumentException("Szturm teraz nie trwa.");
                    long viewers = round.fighters.values().stream().filter(entry -> entry.rewardQueued && !entry.alive).count();
                    if (viewers >= 20) throw new IllegalArgumentException("Widownia jest pełna.");
                    if (enter(round, player, true)) sender.sendMessage("Widownia Szturmu Hordy • /event leave.");
                }
                case "status" -> {
                    Round round = rounds.get(0);
                    if (round != null) sender.sendMessage("Szturm Hordy • " + round.mode.label + " • fala " + round.wave + "/15.");
                    else if (announced != null) sender.sendMessage("Zapisy do Szturmu • " + signups.size() + "/" + MAX_FIGHTERS + " • /event horde join.");
                    else sender.sendMessage("Trening solo: /event horde train. Widownia: /event horde watch.");
                }
                default -> sender.sendMessage("/event horde <join|train|watch|status>");
            }
        } catch (IllegalArgumentException ex) { sender.sendMessage(ex.getMessage()); }
    }

    private Player player(CommandSender sender) {
        if (sender instanceof Player player) return player;
        throw new IllegalArgumentException("Użyj tego polecenia w grze.");
    }

    private void admin(CommandSender sender) {
        if (!sender.hasPermission("krzywyevents.admin")) throw new IllegalArgumentException("Brak uprawnień.");
    }

    private boolean available(Player player) {
        UUID id = player.getUniqueId();
        return state.data() != null && !state.has(id) && !player.isDead() && !player.isInsideVehicle()
            && !player.getPersistentDataContainer().has(FLORIDA, PersistentDataType.BYTE)
            && !busy(id) && !plugin.isClockBusy(id) && !plugin.isParkourBusy(id) && !plugin.isPvpBusy(id);
    }

    private void checkAvailable(Player player) {
        if (player.getPersistentDataContainer().has(FLORIDA, PersistentDataType.BYTE))
            throw new IllegalArgumentException("Poczekaj, aż skończy się działanie Florydy.");
        if (!available(player)) throw new IllegalArgumentException("Najpierw zakończ inną rozgrywkę lub przywróć ekwipunek.");
    }

    private World world() {
        World world = Bukkit.getWorld(EventWorld.NAME);
        if (world == null || world.getDifficulty() == Difficulty.PEACEFUL)
            throw new IllegalArgumentException("Horda wymaga świata eventowego bez trybu Peaceful.");
        return world;
    }

    private void start() {
        if (announced == null) throw new IllegalArgumentException("Najpierw otwórz zapisy przez /event horde open.");
        List<Player> ready = signups.stream().map(Bukkit::getPlayer)
            .filter(player -> player != null && available(player)).toList();
        if (ready.isEmpty()) throw new IllegalArgumentException("Brak graczy gotowych do Szturmu.");
        prepare(world(), 0);
        Round round = new Round(announced, 0);
        for (Player player : ready) enter(round, player, false);
        if (round.fighters.isEmpty()) throw new IllegalArgumentException("Nie udało się wpisać graczy do areny.");
        announced = null;
        signups.clear();
        begin(round);
    }

    private void train(Player player) {
        checkAvailable(player);
        for (int arena = 1; arena <= TRAINING_ARENAS; arena++) {
            if (rounds.containsKey(arena)) continue;
            prepare(world(), arena);
            Round round = new Round(Mode.TRAIN, arena);
            if (enter(round, player, false)) begin(round);
            return;
        }
        throw new IllegalArgumentException("Wszystkie areny treningowe są zajęte.");
    }

    private void begin(Round round) {
        rounds.put(round.arena, round);
        round.nextWave = clock + round.mode.breakSeconds * 20L;
        announce(round, "Przygotuj się do pierwszej fali. Wyjście: /event leave.");
    }

    private int x(int arena) { return CENTER_X + arena * 64; }

    private Location at(int arena, double dx, double dy, double z) {
        return new Location(Bukkit.getWorld(EventWorld.NAME), x(arena) + dx + .5, FLOOR + dy, z + .5);
    }

    private Location gallery(Round round) {
        Location location = at(round.arena, 0, 7, -25);
        location.setYaw(0);
        return location;
    }

    private void prepare(World world, int arena) {
        var key = new NamespacedKey(plugin, builtArena.getKey() + "_" + arena);
        int x = x(arena);
        if (world.getPersistentDataContainer().has(key, PersistentDataType.BYTE)) {
            for (int dx = -RADIUS + 1; dx < RADIUS; dx++)
                for (int z = -RADIUS + 1; z < RADIUS; z++)
                    removeWeb(new Location(world, x + dx, FLOOR + 1, z));
            return;
        }
        Material floor = arena == 0 ? Material.DEEPSLATE_TILES : Material.STONE_BRICKS;
        EventWorld.fill(world, x - RADIUS, FLOOR, -RADIUS, x + RADIUS, FLOOR, RADIUS, floor);
        for (int edge : new int[]{-RADIUS, RADIUS}) {
            EventWorld.fill(world, x + edge, FLOOR + 1, -RADIUS, x + edge, FLOOR + 9, RADIUS, Material.POLISHED_BLACKSTONE_BRICKS);
            EventWorld.fill(world, x - RADIUS, FLOOR + 1, edge, x + RADIUS, FLOOR + 9, edge, Material.POLISHED_BLACKSTONE_BRICKS);
        }
        for (int dx = -16; dx <= 16; dx += 8)
            for (int z = -16; z <= 16; z += 8)
                EventWorld.set(world, x + dx, FLOOR, z, Material.SEA_LANTERN);
        for (int dx : new int[]{-11, 11})
            for (int z : new int[]{-10, 10}) {
                EventWorld.fill(world, x + dx - 1, FLOOR + 1, z - 1, x + dx + 1, FLOOR + 2, z + 1, Material.CRACKED_DEEPSLATE_BRICKS);
                EventWorld.set(world, x + dx, FLOOR + 3, z, Material.LANTERN);
            }
        EventWorld.fill(world, x - 12, FLOOR + 6, -28, x + 12, FLOOR + 6, -22, Material.DARK_OAK_PLANKS);
        EventWorld.fill(world, x - 12, FLOOR + 7, -22, x + 12, FLOOR + 8, -22, Material.GLASS);
        world.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
    }

    private boolean enter(Round round, Player player, boolean viewer) {
        player.closeInventory();
        if (!state.capture(player)) {
            player.sendMessage("Nie udało się zapisać ekwipunku przed wejściem na arenę.");
            return false;
        }
        Location spawn = viewer ? gallery(round) : at(round.arena, (round.fighters.size() % 5 - 2) * 2, 1, 3 + round.fighters.size() / 5 * 2);
        spawn.setYaw(180);
        if (!player.teleport(spawn)) {
            state.restore(player);
            return false;
        }
        Fighter fighter = new Fighter();
        fighter.alive = !viewer;
        fighter.rewardQueued = viewer;
        round.fighters.put(player.getUniqueId(), fighter);
        players.put(player.getUniqueId(), round);
        round.bar.addPlayer(player);
        player.getInventory().clear();
        player.getActivePotionEffects().forEach(effect -> player.removePotionEffect(effect.getType()));
        player.setAbsorptionAmount(0);
        player.setExperienceLevelAndProgress(0);
        player.setFireTicks(0);
        player.setFallDistance(0);
        if (viewer) {
            player.setGameMode(GameMode.SPECTATOR);
            return true;
        }
        player.setGameMode(GameMode.ADVENTURE);
        player.setInvulnerable(false);
        player.setFlying(false);
        player.setAllowFlight(false);
        player.setHealth(player.getMaxHealth());
        player.setFoodLevel(20);
        player.setSaturation(5);
        equip(round, player);
        return true;
    }

    private void equip(Round round, Player player) {
        boolean training = round.mode == Mode.TRAIN;
        var inventory = player.getInventory();
        var sword = new ItemStack(Material.IRON_SWORD);
        if (!training) sword.addEnchantment(Enchantment.SHARPNESS, 1);
        inventory.setItem(0, sword);
        inventory.setItem(1, new ItemStack(Material.BOW));
        inventory.setItem(2, new ItemStack(Material.COOKED_BEEF, training ? 8 : 16));
        inventory.setItem(3, healing());
        if (!training) {
            inventory.setItem(4, new ItemStack(Material.GOLDEN_APPLE));
            inventory.setItem(5, healing());
        }
        inventory.setItem(8, new ItemStack(Material.ARROW, training ? 16 : 32));
        inventory.setHelmet(new ItemStack(training ? Material.CHAINMAIL_HELMET : Material.IRON_HELMET));
        inventory.setChestplate(new ItemStack(Material.IRON_CHESTPLATE));
        inventory.setLeggings(new ItemStack(training ? Material.CHAINMAIL_LEGGINGS : Material.IRON_LEGGINGS));
        inventory.setBoots(new ItemStack(training ? Material.CHAINMAIL_BOOTS : Material.IRON_BOOTS));
        inventory.setItemInOffHand(new ItemStack(Material.SHIELD));
    }

    private ItemStack healing() {
        ItemStack potion = new ItemStack(Material.POTION);
        potion.editMeta(PotionMeta.class, meta -> meta.setBasePotionType(PotionType.HEALING));
        return potion;
    }

    boolean leave(Player player) {
        UUID id = player.getUniqueId();
        if (signups.remove(id) && !busy(id)) {
            player.sendMessage("Wypisano ze Szturmu Hordy.");
            return true;
        }
        Round round = players.get(id);
        if (round == null) {
            if (!state.has(id)) return false;
            state.restore(player);
            return true;
        }
        Fighter fighter = round.fighters.get(id);
        queueReward(round, id, fighter);
        round.bar.removePlayer(player);
        if (!fighter.rewardQueued || !state.restore(player)) {
            fighter.alive = false;
            return true;
        }
        players.remove(id);
        round.fighters.remove(id);
        payout(player);
        return true;
    }

    private void tick() {
        clock += 5;
        for (Round round : List.copyOf(rounds.values())) {
            if (round.finishing) {
                conclude(round, true);
                continue;
            }
            int alive = (int) round.fighters.values().stream().filter(fighter -> fighter.alive).count();
            if (alive == 0) {
                conclude(round, true);
                continue;
            }
            if (round.nextWave > 0) {
                long seconds = Math.max(0, (round.nextWave - clock + 19) / 20);
                round.bar.setTitle(round.mode.label + " • fala " + (round.wave + 1) + "/" + round.mode.waves + " za " + seconds + " s");
                if (clock >= round.nextWave) spawnWave(round, alive);
                continue;
            }
            if (clock >= round.timeout || worldIsPeaceful()) {
                announce(round, "Fala zakończona bez zaliczenia.");
                conclude(round, true);
                continue;
            }
            if (round.mobs.isEmpty()) {
                waveCleared(round);
                continue;
            }
            round.bar.setTitle(round.mode.label + " • fala " + round.wave + "/" + round.mode.waves + " • moby: " + round.mobs.size());
            if (round.mobs.values().stream().anyMatch(minion -> !minion.mob.isValid())) {
                announce(round, "Przeciwnik zniknął. Zachowujesz wynik z ukończonych fal.");
                conclude(round, true);
                continue;
            }
            round.mobs.values().forEach(minion -> pursue(round, minion.mob));
            if (round.telegraph != null && clock >= round.bossAction) unleash(round);
            else if (round.telegraph == null && clock >= round.bossAction) warnBoss(round);
            round.webs.entrySet().removeIf(entry -> {
                if (clock < entry.getValue()) return false;
                removeWeb(entry.getKey());
                return true;
            });
        }
        if (clock % 200 == 0) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (!busy(player.getUniqueId()) && state.restore(player)) payout(player);
            }
        }
    }

    private boolean worldIsPeaceful() {
        World world = Bukkit.getWorld(EventWorld.NAME);
        return world == null || world.getDifficulty() == Difficulty.PEACEFUL;
    }

    private void spawnWave(Round round, int alive) {
        round.wave++;
        round.nextWave = 0;
        round.timeout = clock + 3 * 60 * 20L;
        round.bossAction = clock + 100;
        round.bar.setProgress((double) round.wave / round.mode.waves);
        int stage = (round.wave - 1) / 5;
        boolean training = round.mode == Mode.TRAIN;
        int count = training ? round.wave + 1 : Math.min(42, 3 + stage * 3 + alive * 2 + round.mode.multiplier);
        EntityType[] roster = training || stage == 0 ? EARLY : stage == 1 ? MID : LATE;
        boolean bossWave = round.wave % 5 == 0;
        if (bossWave) {
            if (training) spawn(round, EntityType.ZOMBIE, at(round.arena, 0, 1, -13), Boss.RECRUIT, false, 1.25, 30, "Rekrut Zgniłej Straży");
            else if (stage == 0) spawn(round, EntityType.ZOMBIE, at(round.arena, 0, 1, -13), Boss.CAPTAIN, true, 1.75, 58, "Kapitan Zgniłej Straży");
            else if (stage == 1) spawn(round, EntityType.CAVE_SPIDER, at(round.arena, 0, 1, -13), Boss.MATRON, false, 2.5, 76, "Pajęcza Matrona");
            else {
                Mob mount = spawn(round, EntityType.RAVAGER, at(round.arena, 0, 1, -13), Boss.MOUNT, false, 1.75, 95, "Niszczyciel Komendanta");
                Mob rider = spawn(round, EntityType.VINDICATOR, at(round.arena, 0, 1, -13), Boss.COMMANDER, true, 1.5, 85, "Komendant Hordy");
                mount.addPassenger(rider);
            }
        }
        for (int i = 0; i < count; i++) {
            int side = i % 4;
            int offset = (i / 4 % 7 - 3) * 2;
            Location position = switch (side) {
                case 0 -> at(round.arena, offset, 1, -15);
                case 1 -> at(round.arena, offset, 1, 15);
                case 2 -> at(round.arena, -15, 1, offset);
                default -> at(round.arena, 15, 1, offset);
            };
            EntityType type = roster[ThreadLocalRandom.current().nextInt(roster.length)];
            boolean elite = !training && stage > 0 && i % (round.mode == Mode.NIGHTMARE ? 3 : 5) == 0;
            spawn(round, type, position, null, elite, elite ? 1.15 : 1, elite ? 30 : 18, elite ? "Elita Hordy" : null);
        }
        announce(round, "Fala " + round.wave + "/" + round.mode.waves + (bossWave ? " • boss na arenie!" : ""));
    }

    private Mob spawn(Round round, EntityType type, Location location, Boss boss, boolean armored, double scale, double health, String label) {
        Mob mob = (Mob) location.getWorld().spawnEntity(location, type, org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.CUSTOM);
        if (mob instanceof org.bukkit.entity.Ageable ageable) ageable.setAdult();
        mob.setPersistent(false);
        mob.setRemoveWhenFarAway(false);
        mob.setCanPickupItems(false);
        mob.getPersistentDataContainer().set(arenaMob, PersistentDataType.BYTE, (byte) 1);
        if (label != null) {
            mob.setCustomName(label);
            mob.setCustomNameVisible(true);
        }
        var scaleAttribute = mob.getAttribute(Attribute.SCALE);
        if (scaleAttribute != null) scaleAttribute.setBaseValue(scale);
        var maximum = mob.getAttribute(Attribute.MAX_HEALTH);
        if (maximum != null) maximum.setBaseValue(health * round.mode.health);
        mob.setHealth(mob.getMaxHealth());
        var attack = mob.getAttribute(Attribute.ATTACK_DAMAGE);
        if (attack != null) attack.setBaseValue(Math.min(14, attack.getBaseValue() + round.mode.multiplier - 1));
        if (armored && mob.getEquipment() != null) {
            mob.getEquipment().setHelmet(new ItemStack(Material.IRON_HELMET));
            mob.getEquipment().setChestplate(new ItemStack(Material.IRON_CHESTPLATE));
        }
        int points = boss == Boss.MOUNT ? 3 : boss != null ? 8 : armored ? 3 : 1;
        Minion minion = new Minion(mob, points, boss, new HashMap<>());
        round.mobs.put(mob.getUniqueId(), minion);
        mobs.put(mob.getUniqueId(), round);
        pursue(round, mob);
        return mob;
    }

    private Player nearest(Round round, Location position) {
        Player target = null;
        double distance = Double.POSITIVE_INFINITY;
        for (var entry : round.fighters.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (!entry.getValue().alive || player == null || player.getWorld() != position.getWorld()) continue;
            double candidate = player.getLocation().distanceSquared(position);
            if (candidate < distance) {
                distance = candidate;
                target = player;
            }
        }
        return target;
    }

    private void pursue(Round round, Mob mob) {
        Location here = mob.getLocation();
        if (Math.abs(here.getX() - x(round.arena)) >= RADIUS || Math.abs(here.getZ()) >= RADIUS || here.getY() < FLOOR)
            mob.teleport(at(round.arena, 0, 1, -14));
        if (mob.getTarget() instanceof Player target && alive(round, target)) return;
        mob.setTarget(nearest(round, here));
    }

    private void warnBoss(Round round) {
        round.bossAction = clock + 60;
        for (Minion minion : round.mobs.values()) {
            Boss boss = minion.boss;
            if (boss == null || boss == Boss.MOUNT || !minion.mob.isValid()) continue;
            Mob source = minion.mob;
            Player target = nearest(round, source.getLocation());
            if (target == null) return;
            Vector direction = target.getLocation().toVector().subtract(source.getLocation().toVector()).setY(0);
            if (direction.lengthSquared() < .001) direction = new Vector(0, 0, 1);
            round.telegraph = new Telegraph(boss, source.getUniqueId(), target.getLocation(), direction.normalize());
            round.bossAction = clock + (round.mode == Mode.TRAIN ? 35 : round.mode == Mode.NIGHTMARE ? 19 : 26);
            String message = switch (boss) {
                case MATRON -> "Matrona oznacza podłogę • odejdź od czerwonych cząstek!";
                case COMMANDER -> "Komendant szykuje uderzenie • odsuń się!";
                default -> "Boss szykuje szarżę • uskocz w bok!";
            };
            announce(round, message);
            World world = source.getWorld();
            Location origin = source.getLocation();
            if (boss == Boss.RECRUIT || boss == Boss.CAPTAIN)
                source.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, (int) (round.bossAction - clock), 5));
            if (boss == Boss.MATRON || boss == Boss.COMMANDER)
                world.spawnParticle(Particle.FLAME, boss == Boss.MATRON ? target.getLocation() : origin, 45, 2, .15, 2, 0);
            else for (int step = 1; step <= 8; step++)
                world.spawnParticle(Particle.FLAME, origin.clone().add(direction.clone().multiply(step)).add(0, .2, 0), 2);
            world.playSound(origin, Sound.BLOCK_NOTE_BLOCK_BASS, 1.2f, .65f);
            return;
        }
    }

    private void unleash(Round round) {
        Telegraph attack = round.telegraph;
        round.telegraph = null;
        round.bossAction = clock + (round.mode == Mode.TRAIN ? 185 : round.mode == Mode.NIGHTMARE ? 105 : 145);
        Minion minion = round.mobs.get(attack.mob);
        if (minion == null || !minion.mob.isValid()) return;
        Mob boss = minion.mob;
        Location position = boss.getLocation();
        int damage = round.mode == Mode.TRAIN ? 3 : 4 + round.mode.multiplier * 2;
        if (attack.boss == Boss.MATRON) {
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                Location cell = attack.target.clone().add(dx, 0, dz);
                cell.setY(FLOOR + 1);
                if (inside(round, cell) && cell.getBlock().getType().isAir()) {
                    cell.getBlock().setType(Material.COBWEB, false);
                    round.webs.put(cell.getBlock().getLocation(), clock + 100);
                }
            }
            if (round.mobs.size() < 45)
                spawn(round, EntityType.CAVE_SPIDER, at(round.arena, 0, 1, 13), null, false, .65, 9, null);
            if (round.mode == Mode.NIGHTMARE && round.mobs.size() < 45)
                spawn(round, EntityType.SPIDER, at(round.arena, 0, 1, -13), null, false, .85, 13, null);
            return;
        }
        boolean radial = attack.boss == Boss.COMMANDER && !boss.isInsideVehicle();
        Entity charger = boss.getVehicle() == null ? boss : boss.getVehicle();
        if (!radial) {
            charger.setVelocity(attack.direction.clone().multiply(1.25).setY(.16));
            if (attack.boss != Boss.COMMANDER) boss.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 34, 2));
        }
        for (UUID id : round.fighters.keySet()) {
            Player player = Bukkit.getPlayer(id);
            if (player == null || !alive(round, player)) continue;
            Vector offset = player.getLocation().toVector().subtract(position.toVector());
            double forward = offset.dot(attack.direction);
            boolean hit = radial ? offset.lengthSquared() <= 16
                : forward >= 0 && forward <= 8 && offset.subtract(attack.direction.clone().multiply(forward)).lengthSquared() <= 3;
            if (hit) player.damage(damage, boss);
        }
    }

    private void waveCleared(Round round) {
        round.telegraph = null;
        for (var entry : round.fighters.entrySet()) {
            Fighter fighter = entry.getValue();
            if (!fighter.alive) continue;
            fighter.completed = round.wave;
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player == null) continue;
            if (round.mode == Mode.TRAIN && round.wave == 3)
                player.getInventory().addItem(new ItemStack(Material.ARROW, 8), new ItemStack(Material.COOKED_BEEF, 4));
            else if (round.mode != Mode.TRAIN && round.wave % 5 == 0 && round.wave < 15)
                player.getInventory().addItem(new ItemStack(Material.ARROW, 16), new ItemStack(Material.COOKED_BEEF, 4), healing());
        }
        announce(round, "Ukończono falę " + round.wave + ".");
        if (round.wave == round.mode.waves) conclude(round, true);
        else round.nextWave = clock + round.mode.breakSeconds * 20L;
    }

    private void removeWeb(Location at) {
        if (at.getBlock().getType() == Material.COBWEB) at.getBlock().setType(Material.AIR, false);
    }

    private void conclude(Round round, boolean award) {
        round.finishing = true;
        round.mobs.forEach((id, minion) -> {
            mobs.remove(id);
            minion.mob.remove();
        });
        round.mobs.clear();
        round.webs.keySet().forEach(this::removeWeb);
        round.webs.clear();
        for (var entry : List.copyOf(round.fighters.entrySet())) {
            UUID id = entry.getKey();
            Fighter fighter = entry.getValue();
            if (award) queueReward(round, id, fighter);
            if (award && !fighter.rewardQueued) continue;
            Player player = Bukkit.getPlayer(id);
            if (player != null && !player.isDead() && !state.restore(player) && award) continue;
            players.remove(id);
            round.fighters.remove(id);
            if (player != null) {
                round.bar.removePlayer(player);
                if (award && !player.isDead()) payout(player);
            }
        }
        if (round.fighters.isEmpty() || !award) {
            round.bar.removeAll();
            rounds.remove(round.arena);
        }
    }

    private void announce(Round round, String message) {
        for (UUID id : round.fighters.keySet()) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) player.sendMessage("Horda • " + message);
        }
    }

    private void queueReward(Round round, UUID id, Fighter fighter) {
        if (fighter.rewardQueued) return;
        int coins = round.mode.multiplier * (fighter.score + 2 * fighter.completed + 10 * (fighter.completed / 5));
        int xp = 0;
        List<String> boxes = new ArrayList<>();
        var data = state.data();
        String today = LocalDate.now(WARSAW).toString();
        String day = "trening." + id;
        String oldDay = data.getString(day);
        if (round.mode == Mode.TRAIN && fighter.completed == 5 && !today.equals(oldDay)) {
            coins = 10;
            xp = 30;
            data.set(day, today);
        } else if (round.mode != Mode.TRAIN) {
            for (int i = 0; i < fighter.completed / 5; i++) boxes.add("podstawowa");
            if (fighter.completed == 15 && round.mode == Mode.HARD) boxes.add("lepsza");
            if (fighter.completed == 15 && round.mode == Mode.NIGHTMARE) boxes.addAll(List.of("lepsza", "epicka"));
        }
        String reward = "nagrody." + id + ".horda-" + round.id;
        List<String> special = new ArrayList<>();
        if (round.mode != Mode.TRAIN && fighter.completed == 15) {
            special.add("pastylka_oddechu");
            if (round.mode == Mode.NIGHTMARE && ThreadLocalRandom.current().nextInt(100)
                < Math.clamp(plugin.getConfig().getInt("horde.caritas-percent", 8), 0, 100)) special.add("dzida_caritas");
        }
        boolean pays = coins > 0 || xp > 0 || !boxes.isEmpty() || !special.isEmpty();
        if (pays) {
            data.set(reward + ".monety", coins);
            data.set(reward + ".xp", xp);
            data.set(reward + ".skrzynki", boxes);
            data.set(reward + ".specjalne", special);
            if (!state.save()) {
                data.set(reward, null);
                data.set(day, oldDay);
                return;
            }
        }
        fighter.rewardQueued = true;
        Player player = Bukkit.getPlayer(id);
        if (player != null) player.sendMessage("Horda • ukończone fale: " + fighter.completed + " • zabicia: "
            + fighter.kills + " • asysty: " + fighter.assists + " • nagroda: " + coins + " monet, " + xp + " XP, " + boxes.size() + " skrzynek.");
    }

    private void payout(Player player) {
        var data = state.data();
        if (data == null || player.isDead()) return;
        String root = "nagrody." + player.getUniqueId();
        var pending = data.getConfigurationSection(root);
        if (pending == null) return;
        for (String id : pending.getKeys(false)) {
            String reward = root + "." + id;
            int coins = data.getInt(reward + ".monety");
            List<String> boxes = data.getStringList(reward + ".skrzynki");
            if (coins > 0 && !EventRewards.coins(player.getUniqueId(), coins, id)) continue;
            if (!boxes.isEmpty() && !EventRewards.boxes(player, boxes, id)) continue;
            List<String> special = data.getStringList(reward + ".specjalne");
            if (!special.isEmpty() && !EventRewards.items(player, special, id)) continue;
            int xp = data.getInt(reward + ".xp");
            var receipt = new NamespacedKey(plugin, "horda/" + id);
            if (xp > 0 && !player.getPersistentDataContainer().has(receipt, PersistentDataType.BYTE)) {
                player.giveExp(xp);
                player.getPersistentDataContainer().set(receipt, PersistentDataType.BYTE, (byte) 1);
                player.saveData();
            }
            var saved = data.getConfigurationSection(reward).getValues(false);
            data.set(reward, null);
            if (state.save()) player.sendMessage("Horda • wypłacono nagrodę. Skrzynki: /lootbox. Przedmioty specjalne: /shop claim.");
            else data.createSection(reward, saved);
        }
    }

    private Player attacker(Entity entity) {
        if (entity instanceof Player player) return player;
        if (entity instanceof Projectile missile && missile.getShooter() instanceof Player player) return player;
        return null;
    }

    private boolean alive(Round round, Player player) {
        Fighter fighter = round.fighters.get(player.getUniqueId());
        return fighter != null && fighter.alive && !player.isDead() && player.getWorld() == Bukkit.getWorld(EventWorld.NAME);
    }

    private Entity source(Entity entity) {
        if (entity instanceof Projectile missile && missile.getShooter() instanceof Entity shooter) return shooter;
        return entity;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void sunlight(EntityDamageEvent event) {
        if (!mobs.containsKey(event.getEntity().getUniqueId())) return;
        if (event.getCause() == EntityDamageEvent.DamageCause.FIRE || event.getCause() == EntityDamageEvent.DamageCause.FIRE_TICK) {
            event.setCancelled(true);
            event.getEntity().setFireTicks(0);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void combat(EntityDamageByEntityEvent event) {
        Round targetRound = mobs.get(event.getEntity().getUniqueId());
        Player attacker = attacker(event.getDamager());
        var source = source(event.getDamager());
        Round fromMob = mobs.get(source.getUniqueId());
        var fromPlayer = attacker == null ? null : players.get(attacker.getUniqueId());
        Round fighterRound = event.getEntity() instanceof Player target ? players.get(target.getUniqueId()) : null;
        if (targetRound != null && (attacker == null || !alive(targetRound, attacker))
            || fromMob != null && fighterRound != fromMob
            || fighterRound != null && fromMob != fighterRound
            || fromPlayer != null && targetRound != fromPlayer) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void contribution(EntityDamageByEntityEvent event) {
        Round round = mobs.get(event.getEntity().getUniqueId());
        Player player = attacker(event.getDamager());
        if (round == null || player == null || !alive(round, player) || event.getFinalDamage() <= 0) return;
        Minion minion = round.mobs.get(event.getEntity().getUniqueId());
        if (minion != null && minion.boss != null)
            minion.contributions.merge(player.getUniqueId(), Math.min(minion.mob.getHealth(), event.getFinalDamage()), Double::sum);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void mobDeath(EntityDeathEvent event) {
        UUID id = event.getEntity().getUniqueId();
        Round round = mobs.remove(id);
        if (round == null) return;
        Minion minion = round.mobs.remove(id);
        event.getDrops().clear();
        event.setDroppedExp(0);
        Player killer = event.getEntity().getKiller();
        if (killer != null && alive(round, killer)) {
            Fighter fighter = round.fighters.get(killer.getUniqueId());
            fighter.kills++;
            fighter.score += minion.points;
        }
        if (minion.boss == null) return;
        for (var entry : minion.contributions.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player == null || player == killer || !alive(round, player) || entry.getValue() < minion.mob.getMaxHealth() * .2) continue;
            Fighter fighter = round.fighters.get(entry.getKey());
            fighter.assists++;
            fighter.score += minion.points;
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void fighterDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        Round round = players.get(player.getUniqueId());
        if (round == null) return;
        Fighter fighter = round.fighters.get(player.getUniqueId());
        fighter.alive = false;
        fighter.receivingRespawn = true;
        event.getDrops().clear();
        event.setDroppedExp(0);
        event.setKeepInventory(true);
        event.setKeepLevel(true);
        queueReward(round, player.getUniqueId(), fighter);
    }

    @EventHandler public void respawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        Round round = players.get(id);
        if (round != null && round.fighters.get(id).receivingRespawn) {
            event.setRespawnLocation(gallery(round));
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (players.get(id) != round) return;
                player.getInventory().clear();
                player.setGameMode(GameMode.SPECTATOR);
                round.fighters.get(id).receivingRespawn = false;
                player.sendMessage("Widownia Hordy • /event leave.");
            });
        } else if (state.has(id)) Bukkit.getScheduler().runTask(plugin, () -> {
            if (state.restore(player)) payout(player);
        });
    }

    @EventHandler public void quit(PlayerQuitEvent event) { leave(event.getPlayer()); }
    @EventHandler public void join(PlayerJoinEvent event) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            Player player = event.getPlayer();
            if (player.isOnline() && !busy(player.getUniqueId()) && state.restore(player)) payout(player);
        });
    }

    private boolean inside(Round round, Location location) {
        return location != null && location.getWorld() == Bukkit.getWorld(EventWorld.NAME)
            && Math.abs(location.getX() - x(round.arena) - .5) < RADIUS
            && Math.abs(location.getZ() - .5) < RADIUS && location.getY() >= FLOOR && location.getY() <= FLOOR + 9;
    }

    @EventHandler(ignoreCancelled = true)
    public void move(PlayerMoveEvent event) {
        Round round = players.get(event.getPlayer().getUniqueId());
        if (round == null || event instanceof org.bukkit.event.player.PlayerTeleportEvent) return;
        Fighter fighter = round.fighters.get(event.getPlayer().getUniqueId());
        Location to = event.getTo();
        if (to == null) return;
        if (fighter.alive) {
            if (!inside(round, to)) event.setTo(at(round.arena, 0, 1, 0));
        } else if (to.getWorld() != Bukkit.getWorld(EventWorld.NAME) || Math.abs(to.getX() - x(round.arena)) > 28
            || Math.abs(to.getZ()) > 32 || to.getY() < FLOOR + 2 || to.getY() > FLOOR + 30) {
            event.setTo(gallery(round));
        }
    }

    @EventHandler(ignoreCancelled = true) public void drop(PlayerDropItemEvent event) {
        if (busy(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true) public void pickup(EntityPickupItemEvent event) {
        if (busy(event.getEntity().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true) public void container(InventoryOpenEvent event) {
        if (busy(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true) public void entityInteract(PlayerInteractEntityEvent event) {
        if (busy(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true) public void portal(PlayerPortalEvent event) {
        if (busy(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true) public void explode(EntityExplodeEvent event) {
        if (mobs.containsKey(event.getEntity().getUniqueId())) event.blockList().clear();
    }

    @EventHandler(ignoreCancelled = true) public void target(EntityTargetLivingEntityEvent event) {
        Round round = mobs.get(event.getEntity().getUniqueId());
        if (round != null && event.getTarget() != null
            && (!(event.getTarget() instanceof Player player) || !alive(round, player))) event.setCancelled(true);
    }
}
