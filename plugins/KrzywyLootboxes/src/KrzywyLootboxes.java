package pl.krzywy.loot;

import java.util.*;
import java.time.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.BlockBreakEvent;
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

    private final Map<UUID, org.bukkit.inventory.Inventory> displays = new HashMap<>();
    private final Map<org.bukkit.inventory.Inventory, String> completedRolls = new HashMap<>();
    private static final int AGAIN_SLOT = 6;
    private static final int STORAGE_SLOT = 8;

    private NamespacedKey walletKey(String id) { return new NamespacedKey(this, "wallet/" + id); }

    private int count(Player player, String id) {
        return player.getPersistentDataContainer().getOrDefault(walletKey(id), PersistentDataType.INTEGER, 0);
    }

    private void credit(Player player, String id, int amount) {
        player.getPersistentDataContainer().set(walletKey(id), PersistentDataType.INTEGER,
            Math.addExact(count(player, id), amount));
    }

    private void wallet(Player player) {
        var menu = Bukkit.createInventory(null, 27, Component.text("Schowek lootboxów"));
        int slot = 0;
        for (String id : boxes.keySet()) {
            if (slot >= menu.getSize()) break;
            ItemStack icon = token(id, Math.clamp(count(player, id), 1, 64));
            var meta = icon.getItemMeta();
            meta.lore(List.of(Component.text("W schowku: " + count(player, id)),
                Component.text("Kliknij, aby otworzyć • " + box(id).price())));
            icon.setItemMeta(meta);
            menu.setItem(slot++, icon);
        }
        player.openInventory(menu);
        displays.put(player.getUniqueId(), menu);
    }

    @EventHandler public void onDisplayClick(org.bukkit.event.inventory.InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)
            || displays.get(player.getUniqueId()) != event.getView().getTopInventory()) return;
        event.setCancelled(true);
        var menu = event.getView().getTopInventory();
        if (event.getClickedInventory() != menu || !event.getClick().isLeftClick()) return;
        String completed = completedRolls.get(menu);
        int slot = event.getRawSlot();
        boolean back = completed != null && slot == STORAGE_SLOT;
        String id = back ? null : completed != null
            ? slot == AGAIN_SLOT && event.getCurrentItem() != null ? completed : null
            : event.getView().title().equals(Component.text("Schowek lootboxów")) && hasToken(event.getCurrentItem(), null)
                ? tokenId(event.getCurrentItem()) : null;
        if (!back && id == null) return;
        Bukkit.getScheduler().runTask(this, () -> {
            if (!player.isOnline() || displays.get(player.getUniqueId()) != menu
                || player.getOpenInventory().getTopInventory() != menu) return;
            if (back) {
                wallet(player);
                return;
            }
            try { open(player, id); }
            catch (IllegalArgumentException ex) { player.sendMessage(ex.getMessage()); }
        });
    }

    @EventHandler public void onDisplayDrag(org.bukkit.event.inventory.InventoryDragEvent event) {
        if (displays.get(event.getWhoClicked().getUniqueId()) == event.getView().getTopInventory())
            event.setCancelled(true);
    }

    @EventHandler public void onDisplayClose(org.bukkit.event.inventory.InventoryCloseEvent event) {
        displays.remove(event.getPlayer().getUniqueId(), event.getInventory());
        completedRolls.remove(event.getInventory());
    }

    @Override public void onDisable() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (displays.get(player.getUniqueId()) == player.getOpenInventory().getTopInventory())
                player.closeInventory();
        }
    }

    private void showRoll(Player player, String id, List<ItemStack> results, Box box, Component summary) {
        if (results.isEmpty()) return;
        var menu = Bukkit.createInventory(null, 54, Component.text(name(id)));
        player.openInventory(menu);
        displays.put(player.getUniqueId(), menu);

        var previews = new ArrayList<ItemStack>();
        box.rewards.forEach(reward -> previews.add(reward.item));
        if (id.equals(OCTAVE)) {
            SPECIAL.forEach(item -> previews.add(octaveIcon(item)));
            if (Bukkit.getPluginManager().isPluginEnabled("KrzywyCoins"))
                previews.add(resultIcon(Material.GOLD_NUGGET, "10 KrzywyCoins"));
        } else {
            double chance = getConfig().getDouble("boxes." + id + ".jackpot-percent");
            if (chance > 0 && chance <= 100) previews.add(jackpot());
        }

        final int steps = 20;
        final int center = 4;
        ItemStack[] strip = new ItemStack[steps + 9];
        var random = ThreadLocalRandom.current();
        for (int i = 0; i < strip.length; i++) strip[i] = previews.get(random.nextInt(previews.size()));
        strip[steps + center] = results.getFirst();

        var marker = resultIcon(Material.YELLOW_STAINED_GLASS_PANE, "Tutaj zatrzyma się losowanie");
        menu.setItem(center, marker);
        menu.setItem(18 + center, marker);
        long delay = 1;
        for (int frame = 0; frame <= steps; frame++) {
            int offset = frame;
            Bukkit.getScheduler().runTaskLater(this, () -> {
                if (offset == steps && player.isOnline()) player.sendMessage(summary);
                if (displays.get(player.getUniqueId()) != menu) return;
                for (int slot = 0; slot < 9; slot++) menu.setItem(9 + slot, strip[offset + slot].clone());
                if (offset == steps) {
                    menu.setItem(18 + center, resultIcon(Material.LIME_STAINED_GLASS_PANE, "Wynik • wszystkie nagrody poniżej"));
                    for (int i = 0; i < Math.min(results.size(), 27); i++) menu.setItem(27 + i, results.get(i).clone());
                    if (results.size() > 27) menu.setItem(18, results.get(27).clone());
                    completedRolls.put(menu, id);
                    int remaining = count(player, id);
                    for (ItemStack item : player.getInventory().getStorageContents())
                        if (hasToken(item, id)) remaining += item.getAmount();
                    if (remaining > 0) menu.setItem(AGAIN_SLOT,
                        resultIcon(Material.LIME_DYE, "Otwórz następny • zostało " + remaining));
                    menu.setItem(STORAGE_SLOT, resultIcon(Material.CHEST, "Wróć do schowka"));
                    player.playSound(player.getLocation(), org.bukkit.Sound.ENTITY_PLAYER_LEVELUP, 0.6f, 1.4f);
                } else {
                    player.playSound(player.getLocation(), org.bukkit.Sound.UI_BUTTON_CLICK, 0.27f, 1.2f);
                }
            }, delay);
            delay += frame < 10 ? 1 : 2 + (frame - 10) / 2;
        }
    }

    private ItemStack jackpot() {
        var pick = resultIcon(Material.NETHERITE_PICKAXE, "Kilof Przegięcia");
        pick.addUnsafeEnchantment(org.bukkit.enchantments.Enchantment.EFFICIENCY, 15);
        pick.addUnsafeEnchantment(org.bukkit.enchantments.Enchantment.UNBREAKING, 5);
        return pick;
    }

    private ItemStack octaveIcon(String id) {
        return switch (id) {
            case "kremowka" -> resultIcon(Material.PUMPKIN_PIE, "Kremówka");
            case "holy_water" -> resultIcon(Material.POTION, "Woda Święcona");
            case "holy_water_random" -> resultIcon(Material.POTION, "Losowa Woda Święcona");
            default -> resultIcon(Material.HONEY_BOTTLE, "Napój Grzegorza Florydy");
        };
    }

    private ItemStack resultIcon(Material material, String display) {
        ItemStack item = new ItemStack(material);
        item.editMeta(meta -> meta.displayName(Component.text(display)));
        return item;
    }

    private NamespacedKey token;
    private NamespacedKey pity;
    private LocalDate eventStart;
    private LocalDate eventEnd;

    @Override public void onEnable() {
        saveDefaultConfig();
        var config = getConfig();
        var defaults = config.getDefaults();
        if (defaults != null) {
            for (var entry : defaults.getValues(true).entrySet()) {
                if (!(entry.getValue() instanceof org.bukkit.configuration.ConfigurationSection)
                        && !config.contains(entry.getKey(), true)) {
                    config.set(entry.getKey(), entry.getValue());
                }
            }
        }
        config.options().copyDefaults(true);
        token = new NamespacedKey(this, "box");
        pity = new NamespacedKey(this, "oktawowa/pity");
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
            // The one-argument getter resolves defaults for boxes added by a plugin upgrade.
            String configuredPayment = cfg.getString("payment");
            Payment payment;
            try {
                payment = Payment.valueOf(Objects.toString(configuredPayment, "").strip().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException("boxes." + id + ".payment: oczekiwano token, item, levels albo free; jest: "
                    + Objects.toString(configuredPayment, "(brak)"));
            }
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

    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> choices = new ArrayList<>();
        boolean give = sender.hasPermission("krzywylootboxes.give");
        String action = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (args.length == 1) {
            choices.addAll(List.of("open", "storage", "store", "month", "oktawa", "help"));
            if (give) choices.add("give");
        } else if (args.length == 2 && Set.of("open", "otworz").contains(action)
            || args.length == 3 && give && Set.of("give", "daj").contains(action)) {
            choices.addAll(boxes.keySet());
        } else if (args.length == 2 && give && Set.of("give", "daj").contains(action)) {
            Bukkit.getOnlinePlayers().forEach(player -> choices.add(player.getName()));
        }

        String prefix = args.length == 0 ? "" : args[args.length - 1].toLowerCase(java.util.Locale.ROOT);
        return choices.stream().filter(value -> value.toLowerCase(java.util.Locale.ROOT).startsWith(prefix)).toList();
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        args = args.clone();
        if (args.length > 0) args[0] = switch (args[0].toLowerCase(java.util.Locale.ROOT)) {
            case "open" -> "otworz";
            case "storage" -> "schowek";
            case "store" -> "schowaj";
            case "month" -> "miesiac";
            case "help" -> "pomoc";
            case "give" -> "daj";
            default -> args[0];
        };
        if ((args.length == 0 || args.length == 1 && args[0].equalsIgnoreCase("schowek"))
            && sender instanceof Player player) {
            wallet(player);
            return true;
        }
        if (args.length == 0 || args.length == 1 && args[0].equalsIgnoreCase("pomoc")) {
            boxes.forEach((id, box) -> sender.sendMessage(name(id) + " [" + id + "] — " + box.price()));
            sender.sendMessage("/lootbox otworz <typ>");
            sender.sendMessage("/lootbox oktawa — termin eventu i gwarancja");
            if (sender.hasPermission("krzywylootboxes.give")) sender.sendMessage("/lootbox daj <gracz> <typ> [ilość]");
            return true;
        }
        try {
            if (args.length == 1 && args[0].equalsIgnoreCase("miesiac")) {
                int activity = (java.time.YearMonth.now(WARSAW).getMonthValue() - 1) % MONTH_GOAL.length;
                int progress = 0;
                if (sender instanceof Player player) {
                    var data = player.getPersistentDataContainer();
                    if (java.time.YearMonth.now(WARSAW).toString().equals(data.get(new NamespacedKey(this, "miesiac/data"), PersistentDataType.STRING)))
                        progress = data.getOrDefault(new NamespacedKey(this, "miesiac/postep"), PersistentDataType.INTEGER, 0);
                }
                sender.sendMessage("Wyzwanie miesiąca • " + MONTH_ACTIVITY[activity] + " • " + progress + "/"
                    + MONTH_GOAL[activity] + " • podstawowy lootbox i 15 XP.");
            } else if (args.length == 1 && args[0].equalsIgnoreCase("schowaj") && sender instanceof Player player) {
                ItemStack held = player.getInventory().getItemInMainHand();
                if (!hasToken(held, null)) throw new IllegalArgumentException("Trzymaj fizyczny lootbox w dłoni.");
                String id = tokenId(held);
                box(id);
                credit(player, id, held.getAmount());
                player.getInventory().setItemInMainHand(null);
                player.sendMessage("Przeniesiono " + held.getAmount() + " × " + name(id) + " do schowka.");
            } else if (args.length == 1 && args[0].equalsIgnoreCase("oktawa")) {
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
                credit(player, id, integer(amount, 1, 64));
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
                credit(player, id, 1);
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
        credit(player, id, 1);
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
        if (count(player, id) > 0) credit(player, id, -1);
        else consume(player, box, id, true);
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
        var results = new ArrayList<ItemStack>();
        for (int i = 0; i < box.rolls; i++) {
            int roll = random.nextInt(pool.stream().mapToInt(Reward::weight).sum());
            int index = 0;
            while (roll >= pool.get(index).weight) roll -= pool.get(index++).weight;
            ItemStack item = pool.remove(index).item.clone();
            summary.add(item.getAmount() + " × " + item.getType());
            deliver(player, item);
            results.add(item);
        }
        double chance = getConfig().getDouble("boxes." + id + ".jackpot-percent");
        if (chance > 0 && chance <= 100 && random.nextDouble(100) < chance) {
            var pick = jackpot();
            deliver(player, pick);
            results.add(pick);
            summary.add("JACKPOT: Kilof Przegięcia");
        }
        showRoll(player, id, results, box, Component.text("🎁 " + name(id) + " — " + summary));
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
                credit(player, OCTAVE, 1);
                player.sendMessage("Nie udało się wydać specjalnej nagrody. Skrzynka wróciła do schowka.");
                return;
            }
            data.set(pity, PersistentDataType.INTEGER, 0);
            ItemStack icon = octaveIcon(item);
            showRoll(player, OCTAVE, List.of(icon), box,
                Component.text("Oktawowy Lootbox — specjalna nagroda! ").append(icon.getItemMeta().displayName()));
        } else {
            data.set(pity, PersistentDataType.INTEGER, misses + 1);
            if (random.nextBoolean() && Bukkit.getPluginManager().isPluginEnabled("KrzywyCoins")
                    && Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "krzywycoins:monety daj " + player.getName() + " 10")) {
                showRoll(player, OCTAVE, List.of(resultIcon(Material.GOLD_NUGGET, "10 KrzywyCoins")), box,
                    Component.text("Oktawowy Lootbox — 10 KrzywyCoins."));
            } else {
                int roll = random.nextInt(box.rewards.stream().mapToInt(Reward::weight).sum());
                for (Reward reward : box.rewards) {
                    if (roll < reward.weight) {
                        deliver(player, reward.item.clone());
                        showRoll(player, OCTAVE, List.of(reward.item.clone()), box,
                            Component.text("Oktawowy Lootbox — " + reward.item.getAmount() + " × " + reward.item.getType() + "."));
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
        if (ThreadLocalRandom.current().nextDouble(100) >= percent) return;
        credit(player, OCTAVE, 1);
        player.sendMessage("Zdobywasz Oktawowy Lootbox!");
    }

    private double miningChance(Material material) {
        return material.name().endsWith("_ORE") || material == Material.ANCIENT_DEBRIS ? 2.0 : 0.10;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMiningBreak(BlockBreakEvent event) {
        tryEarn(event.getPlayer(), miningChance(event.getBlock().getType()));
        monthly(event.getPlayer(), 0);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOctaveFishing(PlayerFishEvent event) {
        if (event.getState() == PlayerFishEvent.State.CAUGHT_FISH) {
            tryEarn(event.getPlayer(), 4);
            monthly(event.getPlayer(), 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOctaveKill(EntityDeathEvent event) {
        if (event.getEntity() instanceof org.bukkit.entity.Enemy && event.getEntity().getKiller() != null) {
            tryEarn(event.getEntity().getKiller(), 1);
            monthly(event.getEntity().getKiller(), 2);
        }
    }

    private static final String[] MONTH_ACTIVITY = {"kopanie", "łowienie", "pokonywanie potworów"};
    private static final int[] MONTH_GOAL = {300, 20, 45};

    private void monthly(Player player, int activity) {
        if (!getConfig().getBoolean("miesiace.enabled", true) || player.getGameMode() != GameMode.SURVIVAL
            || player.getWorld().getName().equals("krzywy_eventy") || !boxes.containsKey("podstawowa")) return;
        var month = java.time.YearMonth.now(WARSAW);
        if ((month.getMonthValue() - 1) % MONTH_GOAL.length != activity) return;
        var data = player.getPersistentDataContainer();
        var key = new NamespacedKey(this, "miesiac/postep");
        var monthKey = new NamespacedKey(this, "miesiac/data");
        int progress = month.toString().equals(data.get(monthKey, PersistentDataType.STRING))
            ? data.getOrDefault(key, PersistentDataType.INTEGER, 0) : 0;
        if (progress == 0) data.set(monthKey, PersistentDataType.STRING, month.toString());
        progress++;
        if (progress >= MONTH_GOAL[activity]) {
            progress = 0;
            credit(player, "podstawowa", 1);
            player.giveExp(15);
            player.sendMessage("Wyzwanie miesiąca • podstawowy lootbox w schowku i +15 XP.");
        }
        data.set(key, PersistentDataType.INTEGER, progress);
    }

    private void deliver(Player player, ItemStack item) {
        for (ItemStack extra : player.getInventory().addItem(item).values()) {
            player.getWorld().dropItem(player.getLocation(), extra, drop -> drop.setOwner(player.getUniqueId()));
        }
    }
}
