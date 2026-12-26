package pl.krzywy.loot;

import java.util.*;
import java.time.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerFishEvent;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

public final class KrzywyLootboxes extends JavaPlugin implements org.bukkit.event.Listener {
    private enum Payment { TOKEN, ITEM, LEVELS, FREE }
    private record Reward(ItemStack item, int weight) {}
    private record Box(Payment payment, Material material, int cost, int rolls, List<Reward> rewards) {
        String price() {
            return switch (payment) {
                case TOKEN -> "1 skrzynka z ekwipunku";
                case ITEM -> cost + " × " + material;
                case LEVELS -> cost + " poziomów XP";
                case FREE -> "za darmo";
            };
        }
    }

    private final Map<String, Box> boxes = new LinkedHashMap<>();
    private static final String OCTAVE = "oktawowa";
    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");
    private static final List<String> SPECIAL = List.of("kremowka", "holy_water", "holy_water_random", "grzegorz_florida");

    private NamespacedKey token;
    private NamespacedKey pity;
    private NamespacedKey daily;
    private LocalDate eventStart;
    private LocalDate eventEnd;

    @Override public void onEnable() {
        saveDefaultConfig();
        getConfig().options().copyDefaults(true);
        token = new NamespacedKey(this, "box");
        pity = new NamespacedKey(this, "oktawowa/pity");
        daily = new NamespacedKey(this, "oktawowa/daily");
        try {
            eventStart = LocalDate.parse(getConfig().getString("oktawa.od"));
            eventEnd = LocalDate.parse(getConfig().getString("oktawa.do"));
            if (eventEnd.isBefore(eventStart)) throw new IllegalArgumentException("Niepoprawny przedział oktawy.");
            loadBoxes();
            saveConfig();
            getServer().getPluginManager().registerEvents(this, this);
        } catch (IllegalArgumentException | java.time.format.DateTimeParseException ex) {
            getLogger().severe(ex.getMessage());
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    private void loadBoxes() {
        var root = getConfig().getConfigurationSection("boxes");
        if (root == null) throw new IllegalArgumentException("Brak sekcji boxes.");
        for (String id : root.getKeys(false)) {
            var cfg = root.getConfigurationSection(id);
            if (cfg == null || !id.matches("[a-z0-9_-]+")) throw new IllegalArgumentException("Niepoprawna skrzynka: " + id);
            Payment payment = Payment.valueOf(cfg.getString("payment", "").toUpperCase(Locale.ROOT));
            Material material = payment == Payment.ITEM ? material(cfg.getString("cost-item")) : null;
            int cost = payment == Payment.ITEM || payment == Payment.LEVELS ? integer(cfg.get("cost"), 1, 2000) : 1;
            var rewards = new ArrayList<Reward>();
            Set<Material> seen = EnumSet.noneOf(Material.class);
            for (var entry : cfg.getMapList("rewards")) {
                Material reward = material(Objects.toString(entry.get("item"), ""));
                if (!seen.add(reward)) throw new IllegalArgumentException("Powtórzona nagroda: " + reward);
                int amount = integer(entry.get("amount"), 1, reward.getMaxStackSize());
                rewards.add(new Reward(new ItemStack(reward, amount), integer(entry.get("weight"), 1, 100000)));
            }
            int rolls = integer(cfg.get("rolls"), 1, Math.min(27, rewards.size()));
            boxes.put(id, new Box(payment, material, cost, rolls, rewards));
        }
    }

    private Material material(String name) {
        Material result = Material.matchMaterial(Objects.toString(name, ""));
        if (result == null || !result.isItem() || result.isAir()) throw new IllegalArgumentException("Nieznany item: " + name);
        return result;
    }

    private int integer(Object value, int min, int max) {
        if (value instanceof Integer n && n >= min && n <= max) return n;
        throw new IllegalArgumentException("Oczekiwano liczby całkowitej " + min + "–" + max + ", jest: " + value);
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            boxes.forEach((id, box) -> sender.sendMessage(name(id) + " [" + id + "] — " + box.price()));
            sender.sendMessage("/lootbox otworz <typ>");
            sender.sendMessage("/lootbox oktawa — termin eventu i gwarancja");
            if (sender.hasPermission("krzywylootboxes.give")) sender.sendMessage("/lootbox daj <gracz> <typ> [ilość]");
            return true;
        }
        try {
            if (args.length == 1 && args[0].equalsIgnoreCase("oktawa")) {
                sender.sendMessage("Oktawa: " + eventStart + " – " + eventEnd + " (Europe/Warsaw, obie daty włącznie).");
                if (sender instanceof Player player) sendProgress(player);
            } else if (args.length == 2 && args[0].equalsIgnoreCase("otworz") && sender instanceof Player player) {
                open(player, args[1].toLowerCase(Locale.ROOT));
            } else if ((args.length == 3 || args.length == 4) && args[0].equalsIgnoreCase("daj")
                && sender.hasPermission("krzywylootboxes.give")) {
                Player player = Bukkit.getPlayerExact(args[1]);
                if (player == null) throw new IllegalArgumentException("Gracz musi być online.");
                String id = args[2].toLowerCase(Locale.ROOT);
                box(id);
                int amount = args.length == 4 ? Integer.parseInt(args[3]) : 1;
                deliver(player, token(id, integer(amount, 1, 64)));
                sender.sendMessage("Wydano skrzynkę " + id + " ×" + amount + " dla " + player.getName() + ".");
            } else {
                sender.sendMessage("Użyj /lootbox, żeby zobaczyć dostępne komendy.");
            }
        } catch (IllegalArgumentException ex) {
            sender.sendMessage("Lootbox: " + ex.getMessage());
        }
        return true;
    }

    private Box box(String id) {
        Box box = boxes.get(id);
        if (box == null) throw new IllegalArgumentException("Nieznany typ: " + id);
        return box;
    }

    private ItemStack token(String id, int amount) {
        var item = new ItemStack(Material.CHEST, amount);
        var meta = item.getItemMeta();
        meta.displayName(Component.text(name(id)));
        if (!id.equals(OCTAVE)) meta.setItemModel(new NamespacedKey(this, id));
        String price = box(id).payment == Payment.TOKEN ? "Bez opłaty" : box(id).price();
        meta.lore(List.of(Component.text("Postaw, żeby otworzyć"), Component.text(price)));
        meta.getPersistentDataContainer().set(token, PersistentDataType.STRING, id);
        item.setItemMeta(meta);
        return item;
    }

    @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST, ignoreCancelled = true)
    public void checkPlacement(org.bukkit.event.block.BlockPlaceEvent event) {
        if (!hasToken(event.getItemInHand(), null)) return;
        try {
            String id = tokenId(event.getItemInHand());
            checkOctaveItems(id);
            Box box = box(id);
            pay(event.getPlayer(), box, false);
        } catch (IllegalArgumentException ex) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(ex.getMessage());
        }
    }

    @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(org.bukkit.event.block.BlockPlaceEvent event) {
        if (!hasToken(event.getItemInHand(), null)) return;
        String id = tokenId(event.getItemInHand());
        Box box = box(id);
        var block = event.getBlockPlaced();
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTask(this, () -> {
            if (block.getType() != Material.CHEST) return;
            event.getBlockReplacedState().update(true, true);
            if (!player.isOnline()) {
                player.getWorld().dropItem(block.getLocation().add(.5, .5, .5), token(id, 1),
                    drop -> drop.setOwner(player.getUniqueId()));
                return;
            }
            try {
                checkOctaveItems(id);
                pay(player, box, true);
            } catch (IllegalArgumentException ex) {
                deliver(player, token(id, 1));
                player.sendMessage(ex.getMessage());
                return;
            }
            reward(player, id, box);
        });
    }

    @org.bukkit.event.EventHandler
    public void onAdvancement(org.bukkit.event.player.PlayerAdvancementDoneEvent event) {
        String id = getConfig().getString("awans." + event.getAdvancement().getKey());
        if (id == null || !boxes.containsKey(id)) return;
        String advancement = event.getAdvancement().getKey().toString();
        var key = new NamespacedKey(this, "award/" + advancement.replace(':', '/'));
        Player player = event.getPlayer();
        if (player.getPersistentDataContainer().has(key, PersistentDataType.BYTE)) return;
        player.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        deliver(player, token(id, 1));
        player.sendMessage("Za osiągnięcie otrzymujesz: " + name(id));
    }

    private String tokenId(ItemStack item) {
        return item.getItemMeta().getPersistentDataContainer().get(token, PersistentDataType.STRING);
    }

    private String name(String id) {
        return getConfig().getString("boxes." + id + ".name", id);
    }

    private boolean hasToken(ItemStack item, String id) {
        if (item == null || item.getType() != Material.CHEST || !item.hasItemMeta()) return false;
        String tagged = item.getItemMeta().getPersistentDataContainer().get(token, PersistentDataType.STRING);
        return tagged != null && (id == null || id.equals(tagged));
    }

    private void open(Player player, String id) {
        Box box = box(id);
        checkOctaveItems(id);
        // Preserve the command for existing players. The place path consumes the physical box.
        pay(player, box, false);
        consume(player, box, id, true);
        pay(player, box, true);
        reward(player, id, box);
    }

    private void pay(Player player, Box box, boolean apply) {
        if (box.payment == Payment.LEVELS) {
            if (player.getLevel() < box.cost) throw new IllegalArgumentException("Potrzebujesz " + box.price() + ".");
            if (apply) player.giveExpLevels(-box.cost);
        } else if (box.payment == Payment.ITEM) {
            consume(player, box, null, apply);
        }
    }

    private void consume(Player player, Box box, String id, boolean apply) {
            var inventory = player.getInventory();
            ItemStack[] slots = inventory.getStorageContents();
            int remaining = id == null ? box.cost : 1;
            for (int i = 0; i < slots.length && remaining > 0; i++) {
                ItemStack slot = slots[i];
                boolean match = id != null ? hasToken(slot, id)
                    : slot != null && slot.getType() == box.material && slot.isSimilar(new ItemStack(box.material));
                if (!match) continue;
                int take = Math.min(remaining, slot.getAmount());
                remaining -= take;
                if (take == slot.getAmount()) slots[i] = null;
                else {
                    slots[i] = slot.clone();
                    slots[i].setAmount(slot.getAmount() - take);
                }
            }
            if (remaining > 0) throw new IllegalArgumentException("Potrzebujesz: " + (id == null ? box.price() : "1 skrzynka " + name(id)) + ".");
            if (apply) inventory.setStorageContents(slots);
    }

    private void reward(Player player, String id, Box box) {
        if (id.equals(OCTAVE)) {
            rewardOctave(player, box);
            return;
        }
        var pool = new ArrayList<>(box.rewards);
        var random = ThreadLocalRandom.current();
        var summary = new StringJoiner(", ");
        for (int i = 0; i < box.rolls; i++) {
            int roll = random.nextInt(pool.stream().mapToInt(Reward::weight).sum());
            int index = 0;
            while (roll >= pool.get(index).weight) roll -= pool.get(index++).weight;
            ItemStack item = pool.remove(index).item.clone();
            summary.add(item.getAmount() + " × " + item.getType());
            deliver(player, item);
        }
        double chance = getConfig().getDouble("boxes." + id + ".jackpot-percent");
        if (chance > 0 && chance <= 100 && random.nextDouble(100) < chance) {
            var pick = new ItemStack(Material.NETHERITE_PICKAXE);
            var meta = pick.getItemMeta();
            meta.displayName(Component.text("Kilof Przegięcia"));
            pick.setItemMeta(meta);
            pick.addUnsafeEnchantment(org.bukkit.enchantments.Enchantment.EFFICIENCY, 15);
            pick.addUnsafeEnchantment(org.bukkit.enchantments.Enchantment.UNBREAKING, 5);
            deliver(player, pick);
            summary.add("JACKPOT: Kilof Przegięcia");
        }
        player.sendMessage("🎁 " + name(id) + " — " + summary);
    }

    private void checkOctaveItems(String id) {
        if (id.equals(OCTAVE) && !Bukkit.getPluginManager().isPluginEnabled("KrzywyItems")) {
            throw new IllegalArgumentException("Oktawowa skrzynka czeka na dostępność KrzywyItems.");
        }
    }

    private int misses(Player player) {
        return Math.clamp(player.getPersistentDataContainer().getOrDefault(pity, PersistentDataType.INTEGER, 0), 0, 9);
    }

    private void sendProgress(Player player) {
        player.sendMessage("Oktawowe Lootboxy — do gwarancji: " + (10 - misses(player)) + " otwarć.");
    }

    private void rewardOctave(Player player, Box box) {
        var random = ThreadLocalRandom.current();
        int misses = misses(player);
        var data = player.getPersistentDataContainer();
        if (misses == 9 || random.nextInt(100) < 15) {
            String item = SPECIAL.get(random.nextInt(SPECIAL.size()));
            if (!Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "krzywyitems:krzywyitems give "
                    + player.getName() + " " + item)) {
                deliver(player, token(OCTAVE, 1));
                player.sendMessage("Nie udało się wydać specjalnej nagrody. Skrzynka wróciła do ekwipunku.");
                return;
            }
            data.set(pity, PersistentDataType.INTEGER, 0);
            player.sendMessage("Oktawowy Lootbox — specjalna nagroda! " + switch (item) {
                case "kremowka" -> "Kremówka";
                case "holy_water" -> "Woda Święcona";
                case "holy_water_random" -> "Losowa Woda Święcona";
                default -> "Napój Grzegorza Florydy";
            });
        } else {
            data.set(pity, PersistentDataType.INTEGER, misses + 1);
            if (random.nextBoolean() && Bukkit.getPluginManager().isPluginEnabled("KrzywyCoins")
                    && Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "krzywycoins:monety daj " + player.getName() + " 10")) {
                player.sendMessage("Oktawowy Lootbox — 10 KrzywyCoins.");
            } else {
                int roll = random.nextInt(box.rewards.stream().mapToInt(Reward::weight).sum());
                for (Reward reward : box.rewards) {
                    if (roll < reward.weight) {
                        deliver(player, reward.item.clone());
                        player.sendMessage("Oktawowy Lootbox — " + reward.item.getAmount() + " × " + reward.item.getType() + ".");
                        break;
                    }
                    roll -= reward.weight;
                }
            }
        }
        sendProgress(player);
    }

    private void tryEarn(Player player, double percent) {
        LocalDate date = LocalDate.now(WARSAW);
        if (date.isBefore(eventStart) || date.isAfter(eventEnd) || player.getGameMode() != GameMode.SURVIVAL) return;
        var data = player.getPersistentDataContainer();
        String prefix = date + "/";
        String value = data.getOrDefault(daily, PersistentDataType.STRING, "");
        int count = value.startsWith(prefix) ? Integer.parseInt(value.substring(prefix.length())) : 0;
        if (count >= 3 || ThreadLocalRandom.current().nextDouble(100) >= percent) return;
        data.set(daily, PersistentDataType.STRING, prefix + (count + 1));
        deliver(player, token(OCTAVE, 1));
        player.sendMessage("Zdobywasz Oktawowy Lootbox! Dzisiaj: " + (count + 1) + "/3.");
    }

    private double miningChance(Material material) {
        if (material == Material.STONE || material == Material.DEEPSLATE) return 0.10;
        return material.name().endsWith("_ORE") || material == Material.ANCIENT_DEBRIS ? 2.0 : 0;
    }

    private NamespacedKey blockKey(org.bukkit.block.Block block) {
        return new NamespacedKey(this, "oktawowa/blok/" + (block.getX() & 15) + "/" + block.getY() + "/" + (block.getZ() & 15));
    }

    private void rememberArtificial(org.bukkit.block.Block block, Material material) {
        if (miningChance(material) > 0) {
            block.getChunk().getPersistentDataContainer().set(blockKey(block), PersistentDataType.BYTE, (byte) 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMiningPlace(BlockPlaceEvent event) {
        rememberArtificial(event.getBlockPlaced(), event.getBlockPlaced().getType());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMiningForm(BlockFormEvent event) {
        rememberArtificial(event.getBlock(), event.getNewState().getType());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMiningBreak(BlockBreakEvent event) {
        var block = event.getBlock();
        double chance = miningChance(block.getType());
        if (chance == 0) return;
        var data = block.getChunk().getPersistentDataContainer();
        var key = blockKey(block);
        if (data.has(key, PersistentDataType.BYTE)) {
            data.remove(key);
        } else {
            tryEarn(event.getPlayer(), chance);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOctaveFishing(PlayerFishEvent event) {
        if (event.getState() == PlayerFishEvent.State.CAUGHT_FISH) tryEarn(event.getPlayer(), 4);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOctaveKill(EntityDeathEvent event) {
        if (event.getEntity() instanceof org.bukkit.entity.Enemy && event.getEntity().getKiller() != null) {
            tryEarn(event.getEntity().getKiller(), 1);
        }
    }

    private void deliver(Player player, ItemStack item) {
        for (ItemStack extra : player.getInventory().addItem(item).values()) {
            player.getWorld().dropItem(player.getLocation(), extra, drop -> drop.setOwner(player.getUniqueId()));
        }
    }
}
