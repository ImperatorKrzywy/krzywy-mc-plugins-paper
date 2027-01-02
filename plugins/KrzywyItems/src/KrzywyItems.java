package com.imperatorkrzywy.krzywyitems;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import java.util.HashMap;
import java.util.UUID;
import org.bukkit.Registry;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;

public final class KrzywyItems extends JavaPlugin implements Listener {
    private record Blessing(PotionEffectType type, String name, int seconds, int level, int weight) {}

    private record Florida(int level, int seconds, int delay, int interval, int hits, double hearts) {
        int lastHit() {
            return delay + interval * (hits - 1);
        }

        String damageDescription() {
            String amount = java.math.BigDecimal.valueOf(hearts).stripTrailingZeros().toPlainString().replace('.', ',');
            return "Duszenie: " + hits + " × " + amount + " serca (" + delay + "–" + lastHit() + " s)";
        }
    }

    private Florida florida;
    private NamespacedKey activeFlorida;
    private final EliteHeadwear headwear = new EliteHeadwear(this);

    private static final byte STANDARD = 1;
    private static final byte RANDOM = 2;
    private static final byte KREMOWKA = 3;
    private static final byte FLORIDA = 4;
    private static final byte PASTYLKA = 5;
    private static final byte DZIDA = 6;
    private static final class FloridaDose {
        BukkitTask task;
        final PotionEffect previousStrength;
        final long started;
        final boolean grantedStrength;
        boolean lozengeUsed;
        long protectionUntil;

        FloridaDose(PotionEffect previousStrength, boolean grantedStrength) {
            this.previousStrength = previousStrength;
            this.grantedStrength = grantedStrength;
            started = System.nanoTime();
        }
    }
    private NamespacedKey holyWaterKey;
    private NamespacedKey specialItemKey;
    private final HeadwearEffects headwearEffects = new HeadwearEffects(this);
    private final Map<UUID, FloridaDose> choking = new HashMap<>();
    private final CaritasSpear spear = new CaritasSpear(this);
    private Blessing standardBlessing;
    private List<Blessing> blessings;
    private List<Integer> countWeights;

    @Override
    public void onEnable() {
        holyWaterKey = new NamespacedKey(this, "holy_water");
        specialItemKey = new NamespacedKey(this, "special_item");
        activeFlorida = new NamespacedKey(this, "florida_aktywna");
        saveDefaultConfig();
        try {
            getConfig().options().copyDefaults(true);
            loadBlessings();
            florida = loadFlorida();
            saveConfig();
        } catch (IllegalArgumentException exception) {
            getLogger().severe("Błąd konfiguracji KrzywyItems: " + exception.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        Objects.requireNonNull(getCommand("krzywyitems")).setExecutor(this);
        getServer().getPluginManager().registerEvents(this, this);
        headwearEffects.enable();
        spear.enable();
    }

    private Florida loadFlorida() {
        var config = getConfig();
        Object damage = config.get("florida.choke.hearts-per-hit");
        if (!(damage instanceof Number value) || !Double.isFinite(value.doubleValue())
            || value.doubleValue() <= 0 || value.doubleValue() > 100) {
            throw new IllegalArgumentException("florida.choke.hearts-per-hit musi być liczbą z zakresu (0, 100].");
        }
        return new Florida(
            number(config.get("florida.strength-level"), "florida.strength-level", 1, 255),
            number(config.get("florida.strength-seconds"), "florida.strength-seconds", 1, 3600),
            number(config.get("florida.choke.delay-seconds"), "florida.choke.delay-seconds", 1, 3600),
            number(config.get("florida.choke.interval-seconds"), "florida.choke.interval-seconds", 1, 3600),
            number(config.get("florida.choke.hits"), "florida.choke.hits", 1, 100),
            value.doubleValue()
        );
    }

    private void loadBlessings() {
        var standard = getConfig().getConfigurationSection("holy-water.standard");
        if (standard == null) {
            throw new IllegalArgumentException("Brak sekcji holy-water.standard");
        }
        standardBlessing = readBlessing(standard.getValues(false), 1);
        blessings = new ArrayList<>();
        var usedTypes = new HashSet<PotionEffectType>();
        for (Map<?, ?> entry : getConfig().getMapList("holy-water.random.effects")) {
            Blessing blessing = readBlessing(entry, number(entry.get("weight"), "weight", 1, 10000));
            if (!usedTypes.add(blessing.type())) {
                throw new IllegalArgumentException("Efekt występuje w puli więcej niż raz: " + entry.get("effect"));
            }
            blessings.add(blessing);
        }
        var weights = getConfig().getList("holy-water.random.count-weights");
        if (weights == null || weights.isEmpty() || weights.size() > blessings.size()) {
            throw new IllegalArgumentException("Liczba pozycji count-weights musi mieścić się w zakresie 1–"
                + blessings.size());
        }
        countWeights = weights.stream().map(weight -> number(weight, "count-weights", 0, 10000)).toList();
        if (countWeights.stream().noneMatch(weight -> weight > 0)) {
            throw new IllegalArgumentException("Co najmniej jedna waga liczby efektów musi być dodatnia.");
        }
    }

    private Blessing readBlessing(Map<?, ?> settings, int weight) {
        String id = Objects.toString(settings.get("effect"), "");
        NamespacedKey key = NamespacedKey.fromString(id);
        PotionEffectType type = key == null ? null : Registry.EFFECT.get(key);
        if (type == null) {
            throw new IllegalArgumentException("Nieznany efekt: " + id);
        }
        return new Blessing(type, Objects.toString(settings.get("name"), id),
            number(settings.get("seconds"), "seconds", 1, 86400),
            number(settings.get("level"), "level", 1, 255), weight);
    }

    private int number(Object raw, String name, int min, int max) {
        if (raw instanceof Integer value && value >= min && value <= max) {
            return value;
        }
        throw new IllegalArgumentException(name + " musi być liczbą całkowitą z zakresu " + min + "–" + max);
    }

    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("krzywyitems.give")) return List.of();
        List<String> choices = switch (args.length) {
            case 1 -> List.of("give", "hat");
            case 2 -> args[0].equalsIgnoreCase("give") || args[0].equalsIgnoreCase("hat")
                ? Bukkit.getOnlinePlayers().stream().map(Player::getName).toList() : List.of();
            case 3 -> args[0].equalsIgnoreCase("hat") ? headwear.choices()
                : args[0].equalsIgnoreCase("give")
                    ? List.of("holy_water", "holy_water_random", "kremowka", "grzegorz_florida", "pastylka_oddechu", "dzida_caritas") : List.of();
            default -> List.of();
        };
        String prefix = args.length == 0 ? "" : args[args.length - 1].toLowerCase(java.util.Locale.ROOT);
        return choices.stream().filter(value -> value.toLowerCase(java.util.Locale.ROOT).startsWith(prefix)).toList();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 3 && args[0].equalsIgnoreCase("hat"))
            return headwear.give(sender, args[1], args[2]);
        if ((args.length != 3 && args.length != 4)
            || !args[0].equalsIgnoreCase("give")) {
            return false;
        }

        byte variant = switch (args[2].toLowerCase(Locale.ROOT)) {
            case "holy_water" -> STANDARD;
            case "holy_water_random" -> RANDOM;
            case "kremowka" -> KREMOWKA;
            case "grzegorz_florida", "florida" -> FLORIDA;
            case "pastylka_oddechu" -> PASTYLKA;
            case "dzida_caritas" -> DZIDA;
            default -> 0;
        };
        if (variant == 0) {
            return false;
        }

        int amount;
        try {
            amount = args.length == 4 ? Integer.parseInt(args[3]) : 1;
        } catch (NumberFormatException exception) {
            return false;
        }
        if (amount < 1 || amount > 36) {
            sender.sendMessage("Liczba sztuk musi mieścić się w zakresie 1–36.");
            return true;
        }

        String nickname = args[1];
        if (!nickname.matches("[A-Za-z0-9_.-]{1,32}")) {
            sender.sendMessage("Nieprawidłowy nick gracza.");
            return true;
        }

        Player player = Bukkit.getPlayerExact(nickname);
        if (player == null) {
            String path = pendingPath(nickname, variant);
            getConfig().set(path, getConfig().getLong(path) + amount);
            saveConfig();
            sender.sendMessage("Zapisano " + itemName(variant) + " ×" + amount + " dla " + nickname
                + ". Odbiór przy wejściu na serwer.");
            return true;
        }

        deliver(player, variant, amount);
        sender.sendMessage("Wydano " + itemName(variant) + " ×" + amount + " dla " + player.getName() + ".");
        return true;
    }

    private String pendingPath(String nickname, byte variant) {
        return "pending." + nickname.toLowerCase(Locale.ROOT).replace(".", "~") + "." + variant;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        player.getPersistentDataContainer().remove(activeFlorida);
        for (byte variant : new byte[] {STANDARD, RANDOM, KREMOWKA, FLORIDA, PASTYLKA, DZIDA}) {
            String path = pendingPath(player.getName(), variant);
            long pending = getConfig().getLong(path);
            if (pending <= 0) {
                continue;
            }
            int amount = (int) Math.min(36, pending);
            deliver(player, variant, amount);
            getConfig().set(path, pending == amount ? null : pending - amount);
            saveConfig();
            if (pending > amount) {
                player.sendMessage("Resztę przedmiotów otrzymasz przy kolejnym wejściu.");
            }
        }
    }

    private String itemName(byte variant) {
        return switch (variant) {
            case STANDARD -> "H₂O ✝";
            case RANDOM -> "H₂O ✝ Losowa";
            case KREMOWKA -> "Kremówka";
            case FLORIDA -> "Napój Grzegorza Florydy";
            case PASTYLKA -> "Pastylka Oddechu";
            case DZIDA -> "Dźida Miłosierdzia Caritas";
            default -> throw new IllegalArgumentException("Nieznany przedmiot: " + variant);
        };
    }

    NamespacedKey modelFor(String id, boolean builtIn) {
        String configured = getConfig().getString("models." + id, "").strip();
        NamespacedKey explicit = configured.isEmpty() ? null : NamespacedKey.fromString(configured);
        return explicit != null ? explicit : builtIn ? new NamespacedKey(this, id) : null;
    }

    public ItemStack previewItem(String id) {
        return switch (id) {
            case "holy_water" -> createWater(STANDARD);
            case "holy_water_random" -> createWater(RANDOM);
            case "kremowka" -> createSpecialItem(KREMOWKA);
            case "grzegorz_florida" -> createSpecialItem(FLORIDA);
            case "pastylka_oddechu" -> createSpecialItem(PASTYLKA);
            case "dzida_caritas" -> createSpecialItem(DZIDA);
            default -> null;
        };
    }

    void refreshHeadwear(Player player) {
        var inv = player.getInventory();
        var helmet = inv.getHelmet();
        var refreshed = headwear.refresh(helmet);
        if (refreshed != helmet) inv.setHelmet(refreshed);
    }

    private ItemStack createWater(byte variant) {
        String name = itemName(variant);
        ItemStack bottle = new ItemStack(Material.POTION);
        PotionMeta meta = (PotionMeta) bottle.getItemMeta();
        meta.setBasePotionType(PotionType.WATER);
        boolean random = variant == RANDOM;
        meta.setColor(Color.fromRGB(random ? 0xF5B735 : 0x56C9F5));
        meta.setEnchantmentGlintOverride(random);
        meta.displayName(Component.text(name, random ? NamedTextColor.GOLD : NamedTextColor.AQUA).decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
            Component.text("Woda Święcona", NamedTextColor.GRAY),
            Component.text(random ? "Wypij, by otrzymać losowe błogosławieństwa."
                : describe(standardBlessing), NamedTextColor.GRAY)
        ));
        meta.getPersistentDataContainer().set(holyWaterKey, PersistentDataType.BYTE, variant);
        NamespacedKey model = modelFor(random ? "holy_water_random" : "holy_water", false);
        if (model != null) meta.setItemModel(model);
        bottle.setItemMeta(meta);

        return bottle;
    }

    private ItemStack createSpecialItem(byte variant) {
        if (variant == DZIDA) return spear.create();
        if (variant == PASTYLKA) return createLozenge();
        boolean isCake = variant == KREMOWKA;
        ItemStack item = new ItemStack(isCake ? Material.PUMPKIN_PIE : Material.POTION);
        var meta = item.getItemMeta();
        meta.setItemModel(modelFor(isCake ? "kremowka" : "grzegorz_florida", true));
        if (meta instanceof PotionMeta potion) {
            potion.setBasePotionType(PotionType.WATER);
            potion.setColor(Color.fromRGB(0xDB6D20));
        }
        meta.displayName(Component.text(itemName(variant), NamedTextColor.GOLD)
            .decoration(TextDecoration.ITALIC, false));
        meta.lore(isCake ? List.of(
            Component.text("Upój: mdłości przez 10 s", NamedTextColor.GRAY),
            Component.text("Regeneracja II przez 8 s", NamedTextColor.GRAY)
        ) : List.of(
            Component.text("Siła " + florida.level() + " przez " + florida.seconds() + " s", NamedTextColor.GRAY),
            Component.text(florida.damageDescription(), NamedTextColor.RED)
        ));
        meta.getPersistentDataContainer().set(specialItemKey, PersistentDataType.BYTE, variant);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack createLozenge() {
        ItemStack item = new ItemStack(Material.COOKIE);
        item.editMeta(meta -> {
            meta.displayName(Component.text(itemName(PASTYLKA), NamedTextColor.AQUA).decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(Component.text("Przez 15 s ogranicza duszenie po Florydzie o 75%.", NamedTextColor.GRAY),
                Component.text("Jedna na dawkę. Zachowuje Siłę z napoju.", NamedTextColor.GRAY)));
            meta.setItemModel(modelFor("pastylka_oddechu", true));
            var food = meta.getFood();
            food.setNutrition(0);
            food.setSaturation(0);
            food.setCanAlwaysEat(true);
            meta.setFood(food);
            meta.getPersistentDataContainer().set(specialItemKey, PersistentDataType.BYTE, PASTYLKA);
        });
        return item;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void checkLozenge(PlayerItemConsumeEvent event) {
        var meta = event.getItem().getItemMeta();
        if (meta == null || meta.getPersistentDataContainer().getOrDefault(specialItemKey, PersistentDataType.BYTE, (byte) 0) != PASTYLKA) return;
        FloridaDose dose = choking.get(event.getPlayer().getUniqueId());
        if (dose == null || dose.lozengeUsed) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(dose == null ? "Najpierw wypij Florydę." : "Jedna Pastylka Oddechu na dawkę Florydy.");
        }
    }

    private void deliver(Player player, byte variant, int amount) {
        String name = itemName(variant);
        ItemStack template = variant == STANDARD || variant == RANDOM
            ? createWater(variant) : createSpecialItem(variant);
        ItemStack[] items = new ItemStack[amount];
        for (int index = 0; index < amount; index++) {
            items[index] = template.clone();
        }
        var overflow = player.getInventory().addItem(items);
        for (ItemStack extra : overflow.values()) {
            player.getWorld().dropItem(player.getLocation(), extra,
                drop -> drop.setOwner(player.getUniqueId()));
        }
        player.sendMessage(Component.text("Otrzymujesz " + name + " ×" + amount + ".", NamedTextColor.AQUA));
        if (!overflow.isEmpty()) {
            player.sendMessage(Component.text("Przedmioty, które nie zmieściły się w ekwipunku, leżą przy Tobie.",
                NamedTextColor.YELLOW));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrink(PlayerItemConsumeEvent event) {
        ItemStack item = event.getItem();
        if (!item.hasItemMeta()) {
            return;
        }
        var tags = item.getItemMeta().getPersistentDataContainer();
        byte special = tags.getOrDefault(specialItemKey, PersistentDataType.BYTE, (byte) 0);
        if (special == PASTYLKA) {
            FloridaDose dose = choking.get(event.getPlayer().getUniqueId());
            if (dose != null && !dose.lozengeUsed) {
                dose.lozengeUsed = true;
                dose.protectionUntil = System.nanoTime() + 15_000_000_000L;
                event.getPlayer().sendMessage("Pastylka ogranicza duszenie przez 15 s. Siła działa dalej.");
            }
            return;
        }
        if (special == KREMOWKA && item.getType() == Material.PUMPKIN_PIE) {
            Player player = event.getPlayer();
            player.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 200, 0));
            player.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 160, 1));
            return;
        }
        if (special == FLORIDA && item.getType() == Material.POTION) {
            startFlorida(event.getPlayer());
            return;
        }
        if (item.getType() != Material.POTION) {
            return;
        }
        byte variant = item.getItemMeta().getPersistentDataContainer()
            .getOrDefault(holyWaterKey, PersistentDataType.BYTE, (byte) 0);
        if (variant != STANDARD && variant != RANDOM) {
            return;
        }

        if (variant == STANDARD && endFlorida(event.getPlayer(), true)) {
            event.getPlayer().sendMessage("Woda Święcona zakończyła duszenie i Siłę z Florydy.");
        }
        List<Blessing> selected = variant == STANDARD ? List.of(standardBlessing) : rollBlessings();
        Player player = event.getPlayer();
        List<String> applied = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        for (Blessing blessing : selected) {
            boolean added = player.addPotionEffect(
                new PotionEffect(blessing.type(), blessing.seconds() * 20, blessing.level() - 1)
            );
            (added ? applied : skipped).add(describe(blessing));
        }
        if (!applied.isEmpty()) {
            player.sendMessage(Component.text("Błogosławieństwo: " + String.join(", ", applied), NamedTextColor.AQUA));
        }
        if (!skipped.isEmpty()) {
            player.sendMessage(Component.text("Pominięte efekty: " + String.join(", ", skipped), NamedTextColor.GRAY));
        }
    }

    private void startFlorida(Player player) {
        endFlorida(player, true);
        PotionEffect previous = player.getPotionEffect(PotionEffectType.STRENGTH);
        boolean granted = player.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH,
            florida.seconds() * 20, florida.level() - 1));
        FloridaDose dose = new FloridaDose(previous, granted);
        var damage = DamageSource.builder(DamageType.DROWN).build();
        dose.task = new BukkitRunnable() {
            private int pulses = florida.hits();
            private int elapsed = florida.delay();

            @Override
            public void run() {
                if (pulses > 0) {
                    pulses--;
                    double multiplier = System.nanoTime() < dose.protectionUntil ? 0.25 : 1;
                    player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_HURT_DROWN, 0.65f, 1.0f);
                    player.damage(florida.hearts() * 2 * multiplier, damage);
                }
                if (pulses == 0 && elapsed >= florida.seconds()) endFlorida(player, false);
                elapsed += florida.interval();
            }
        }.runTaskTimer(this, florida.delay() * 20L, florida.interval() * 20L);
        choking.put(player.getUniqueId(), dose);
        player.getPersistentDataContainer().set(activeFlorida, PersistentDataType.BYTE, (byte) 1);
    }

    private boolean endFlorida(Player player, boolean cancelStrength) {
        FloridaDose dose = choking.remove(player.getUniqueId());
        if (dose == null) return false;
        dose.task.cancel();
        player.getPersistentDataContainer().remove(activeFlorida);
        if (cancelStrength && dose.grantedStrength) {
            PotionEffect current = player.getPotionEffect(PotionEffectType.STRENGTH);
            if (current != null && current.getAmplifier() == florida.level() - 1
                && current.getDuration() <= florida.seconds() * 20) {
                player.removePotionEffect(PotionEffectType.STRENGTH);
                PotionEffect previous = dose.previousStrength;
                int elapsed = (int) Math.max(0, (System.nanoTime() - dose.started) / 50_000_000L);
                if (previous != null && (previous.isInfinite() || previous.getDuration() > elapsed)) {
                    player.addPotionEffect(new PotionEffect(previous.getType(),
                        previous.isInfinite() ? previous.getDuration() : previous.getDuration() - elapsed,
                        previous.getAmplifier(), previous.isAmbient(), previous.hasParticles(), previous.hasIcon()));
                }
            }
        }
        return true;
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        endFlorida(event.getEntity(), false);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        endFlorida(event.getPlayer(), true);
    }

    @Override
    public void onDisable() {
        headwearEffects.disable();
        for (Player player : Bukkit.getOnlinePlayers()) endFlorida(player, true);
        choking.clear();
    }

    private String describe(Blessing blessing) {
        return blessing.name() + " (" + blessing.seconds() + " s)";
    }

    private List<Blessing> rollBlessings() {
        int count = weightedIndex(countWeights) + 1;
        List<Blessing> remaining = new ArrayList<>(blessings);
        List<Blessing> selected = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            int effect = weightedIndex(remaining.stream().map(Blessing::weight).toList());
            selected.add(remaining.remove(effect));
        }
        return selected;
    }

    private int weightedIndex(List<Integer> weights) {
        long roll = ThreadLocalRandom.current().nextLong(weights.stream().mapToLong(Integer::longValue).sum());
        for (int index = 0; index < weights.size(); index++) {
            roll -= weights.get(index);
            if (roll < 0) {
                return index;
            }
        }
        throw new IllegalStateException("Invalid blessing weights");
    }
}
