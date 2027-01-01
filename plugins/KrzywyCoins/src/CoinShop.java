package pl.krzywy.coins;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

final class CoinShop implements Listener, org.bukkit.command.TabExecutor {
    private static final long[] UPGRADE_COST = {160, 360, 750, 1400, 2500, 4000};
    private static final long WINDOW = 5 * 60_000L;
    private static final long MAX_SESSION = 20 * 60_000L;
    private static final int PAGE_SIZE = 45;
    private static final int LISTING_LIMIT = 12;
    private static final List<Special> SPECIALS = List.of(
        new Special("kremowka", "Kremówka", Material.PUMPKIN_PIE, 90),
        new Special("holy_water", "Woda Święcona", Material.POTION, 110),
        new Special("holy_water_random", "Losowa Woda Święcona", Material.SPLASH_POTION, 160),
        new Special("grzegorz_florida", "Napój Grzegorza Florydy", Material.HONEY_BOTTLE, 225)
    );

    private record Special(String id, String label, Material icon, long cost) {}
    private record View(Inventory inventory, String type, int page, List<String> offers) {}
    private final KrzywyCoins plugin;
    private final Map<UUID, View> views = new HashMap<>();
    private final NamespacedKey backpackKey;
    private YamlConfiguration data = new YamlConfiguration();

    CoinShop(KrzywyCoins plugin) {
        this.plugin = plugin;
        backpackKey = new NamespacedKey(plugin, "przenosny_plecak");
    }

    Map<String, Object> data() { return data.getValues(false); }

    void load(ConfigurationSection section) {
        if (section != null) section.getValues(true).forEach((key, value) -> {
            if (!(value instanceof ConfigurationSection)) data.set(key, value);
        });
    }

    private String personal(Player player, String field) {
        return "gracze." + player.getUniqueId() + "." + field;
    }

    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> options = args.length == 1 ? switch (command.getName()) {
            case "sklep" -> List.of("sell", "claim");
            case "plecak" -> sender.hasPermission("krzywycoins.admin")
                ? List.of("upgrade", "menu", "set", "remove") : List.of("upgrade", "menu");
            case "schowek" -> sender.hasPermission("krzywycoins.admin")
                ? List.of("menu", "set", "remove") : List.of("menu");
            default -> List.of();
        } : List.of();

        String prefix = args.length == 0 ? "" : args[args.length - 1].toLowerCase(java.util.Locale.ROOT);
        return options.stream().filter(value -> value.toLowerCase(java.util.Locale.ROOT).startsWith(prefix)).toList();
    }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player player)) return true;
        args = args.clone();
        if (args.length > 0) args[0] = switch (args[0].toLowerCase(java.util.Locale.ROOT)) {
            case "sell" -> "wystaw";
            case "claim" -> "odbior";
            case "upgrade" -> "powieksz";
            default -> args[0];
        };

        try {
            switch (cmd.getName()) {
                case "sklep" -> {
                    if (args.length == 0) market(player, 0);
                    else if (args.length == 2 && args[0].equalsIgnoreCase("wystaw")) list(player, args[1]);
                    else if (args.length == 1 && args[0].equalsIgnoreCase("odbior")) mailbox(player);
                    else player.sendMessage("/sklep | /sklep wystaw <cena za trzymany stos> | /sklep odbior");
                }
                case "plecak" -> {
                    if (stationCommand(player, "plecak", Material.BARREL, args)) return true;
                    if (args.length == 0) openBackpack(player);
                    else if (args.length == 1 && args[0].equalsIgnoreCase("powieksz")) {
                        upgradeBackpack(player);
                        openBackpack(player);
                    } else backpackMenu(player);
                }
                case "schowek" -> {
                    if (stationCommand(player, "schowek", Material.ENDER_CHEST, args)) return true;
                    if (args.length == 1 && args[0].equalsIgnoreCase("menu")) reserveMenu(player);
                    else if (args.length == 0) reserve(player);
                }
            }
        } catch (IllegalArgumentException ex) {
            player.sendMessage(ex.getMessage());
        }
        return true;
    }

    private boolean stationCommand(Player player, String type, Material material, String[] args) {
        if (args.length != 1 || !(args[0].equalsIgnoreCase("set") || args[0].equalsIgnoreCase("remove"))) return false;
        if (!player.hasPermission("krzywycoins.admin")) {
            player.sendMessage("Tylko administrator może ustawić punkt obsługi.");
            return true;
        }
        String path = "punkty." + type;
        var previous = data.getLocation(path);
        if (args[0].equalsIgnoreCase("set")) {
            Block target = player.getTargetBlockExact(6);
            if (target == null || target.getType() != material) {
                player.sendMessage("Spójrz na " + (material == Material.BARREL ? "beczkę." : "skrzynię Endu."));
                return true;
            }
            data.set(path, target.getLocation());
        } else data.set(path, null);
        if (!plugin.saveData()) {
            data.set(path, previous);
            throw new IllegalArgumentException("Nie udało się zapisać punktu obsługi.");
        }
        player.sendMessage(args[0].equalsIgnoreCase("set") ? "Punkt obsługi ustawiony." : "Punkt obsługi odłączony.");
        return true;
    }

    private boolean isStation(Block block, String type, Material material) {
        return block != null && block.getType() == material
            && block.getLocation().equals(data.getLocation("punkty." + type));
    }

    private boolean isBackpack(ItemStack item) {
        if (item == null || item.getType() != Material.RABBIT_HIDE || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(backpackKey, PersistentDataType.BYTE);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void useStorage(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;
        if (action == Action.RIGHT_CLICK_BLOCK && event.useInteractedBlock() == org.bukkit.event.Event.Result.DENY) return;
        Player player = event.getPlayer();
        Block block = event.getClickedBlock();
        String command;
        if (isStation(block, "plecak", Material.BARREL)) command = "plecak menu";
        else if (isStation(block, "schowek", Material.ENDER_CHEST)) command = "schowek menu";
        else if (isBackpack(event.getItem())) command = player.isSneaking() ? "plecak menu" : "plecak";
        else return;
        event.setCancelled(true);
        var dispatch = new PlayerCommandPreprocessEvent(player, "/krzywycoins:" + command);
        Bukkit.getPluginManager().callEvent(dispatch);
        String message = dispatch.getMessage();
        if (!dispatch.isCancelled() && message.startsWith("/") && message.length() > 1)
            player.performCommand(message.substring(1));
    }

    private int backpackLevel(Player player) {
        return Math.clamp(data.getInt(personal(player, "poziom")), 0, UPGRADE_COST.length);
    }

    private long backpackCost(int level) {
        return plugin.getConfig().getLong("sklep.plecak.cena-" + (level + 1), UPGRADE_COST[level]);
    }

    private void openBackpack(Player player) {
        int level = backpackLevel(player);
        if (level == 0) backpackMenu(player);
        else storage(player, "plecak", level * 9, "Plecak");
    }

    private void upgradeBackpack(Player player) {
        int level = backpackLevel(player);
        if (level >= UPGRADE_COST.length) {
            player.sendMessage("Plecak ma już maksymalną pojemność.");
            return;
        }
        change(player, personal(player, "poziom"), level + 1, backpackCost(level));
        player.sendMessage("Plecak ma teraz " + ((level + 1) * 9) + " miejsc.");
        if (level == 0) issueBackpack(player);
    }

    private void issueBackpack(Player player) {
        if (java.util.Arrays.stream(player.getInventory().getContents()).anyMatch(this::isBackpack)) {
            player.sendMessage("Masz już przedmiot Plecak w ekwipunku.");
            return;
        }
        ItemStack item = icon(Material.RABBIT_HIDE, "Plecak");
        item.editMeta(meta -> {
            meta.getPersistentDataContainer().set(backpackKey, PersistentDataType.BYTE, (byte) 1);
            meta.lore(List.of(Component.text("Prawy klik otwiera Twój plecak."),
                Component.text("Kucnij i kliknij prawym, aby zarządzać plecakiem.")));
            meta.setMaxStackSize(1);
        });
        if (!player.getInventory().addItem(item).isEmpty()) {
            player.sendMessage("Zwolnij slot i odbierz przedmiot w menu plecaka.");
        } else player.sendMessage("Otrzymujesz przedmiot Plecak.");
    }

    private void backpackMenu(Player player) {
        int level = backpackLevel(player);
        Inventory menu = Bukkit.createInventory(null, 9, Component.text("Plecak • " + level * 9 + " miejsc"));
        if (level > 0) {
            menu.setItem(2, icon(Material.CHEST, "Otwórz plecak"));
            menu.setItem(6, icon(Material.RABBIT_HIDE, "Odbierz przedmiot Plecak"));
        }
        if (level < UPGRADE_COST.length)
            menu.setItem(4, icon(Material.GOLD_INGOT, "Kup 9 miejsc • " + backpackCost(level) + " monet"));
        show(player, new View(menu, "menu-plecak", 0, List.of()));
    }

    private void reserveMenu(Player player) {
        long now = System.currentTimeMillis();
        String path = personal(player, "rezerwa");
        if (now >= data.getLong(path + ".start") && now < data.getLong(path + ".do")) {
            reserve(player);
            return;
        }
        long cost = plugin.getConfig().getLong("sklep.schowek.cena", 180);
        Inventory menu = Bukkit.createInventory(null, 9, Component.text("Schowek monetowy"));
        menu.setItem(4, icon(Material.ENDER_CHEST, "Otwórz 27 miejsc • " + cost + " monet"));
        show(player, new View(menu, "menu-schowek", 0, List.of()));
    }

    private long price(long raw) {
        if (raw < 1 || raw > 1_000_000_000L) throw new IllegalArgumentException("Cena musi wynosić od 1 do 1 000 000 000 monet.");
        return raw;
    }

    private long payable(Player player, long raw) {
        long amount = price(raw);
        if (plugin.getBalance(player.getUniqueId()) < amount)
            throw new IllegalArgumentException("Potrzebujesz " + amount + " monet.");
        return amount;
    }

    private void change(Player player, String path, Object value, long cost) {
        long amount = payable(player, cost);
        UUID id = player.getUniqueId();
        long oldBalance = plugin.getBalance(id);
        Object old = data.get(path);
        if (old instanceof ConfigurationSection section) old = section.getValues(false);
        write(path, value);
        plugin.setShopBalance(id, oldBalance - amount);
        if (!plugin.saveData()) {
            write(path, old);
            plugin.setShopBalance(id, oldBalance);
            throw new IllegalArgumentException("Zapis się nie udał. Saldo przywrócono.");
        }
    }

    private void write(String path, Object value) {
        data.set(path, null);
        if (value instanceof Map<?, ?> map) data.createSection(path, map);
        else data.set(path, value);
    }

    private void reserve(Player player) {
        long now = System.currentTimeMillis();
        String path = personal(player, "rezerwa");
        long start = data.getLong(path + ".start");
        long until = data.getLong(path + ".do");
        if (now >= until || now < start) {
            change(player, path, Map.of("start", now, "do", now + WINDOW),
                plugin.getConfig().getLong("sklep.schowek.cena", 180));
            player.sendMessage("Opłacono dostęp do 27 miejsc w schowku za "
                + plugin.getConfig().getLong("sklep.schowek.cena", 180) + " monet.");
        } else {
            data.set(path + ".do", Math.min(start + MAX_SESSION, now + WINDOW));
            plugin.saveData();
        }
        long expires = data.getLong(path + ".do");
        long minutes = Math.max(1, (expires - now + 59_999) / 60_000);
        storage(player, "schowek", 27, "Schowek • okno " + minutes + " min");
        View view = views.get(player.getUniqueId());
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (views.get(player.getUniqueId()) == view) {
                player.closeInventory();
                player.sendMessage("Czas dostępu do schowka minął.");
            }
        }, Math.max(1, (expires - now + 49) / 50));
    }

    private void storage(Player player, String type, int slots, String title) {
        player.closeInventory();
        Inventory inventory = Bukkit.createInventory(null, slots, Component.text(title));
        for (int i = 0; i < slots; i++) inventory.setItem(i, data.getItemStack(personal(player, type + "." + i)));
        show(player, new View(inventory, type, 0, List.of()));
    }

    private void list(Player player, String value) {
        long amount = price(Long.parseLong(value));
        ItemStack held = player.getInventory().getItemInMainHand();
        if (held.getType().isAir()) throw new IllegalArgumentException("Trzymaj w dłoni stos, który chcesz sprzedać.");
        String seller = player.getUniqueId().toString();
        if (offers().stream().filter(key -> seller.equals(data.getString("oferty." + key + ".gracz"))).count() >= LISTING_LIMIT)
            throw new IllegalArgumentException("Masz już " + LISTING_LIMIT + " ofert.");
        String path = "oferty." + UUID.randomUUID();
        data.set(path + ".gracz", seller);
        data.set(path + ".nick", player.getName());
        data.set(path + ".cena", amount);
        data.set(path + ".item", held.clone());
        player.getInventory().setItemInMainHand(null);
        if (!plugin.saveData()) {
            data.set(path, null);
            player.getInventory().setItemInMainHand(held);
            throw new IllegalArgumentException("Nie udało się zapisać oferty.");
        }
        player.saveData();
        player.sendMessage("Wystawiono " + held.getAmount() + " szt. za " + amount + " monet.");
    }

    private List<String> offers() { return keys("oferty"); }

    private List<String> keys(String path) {
        var section = data.getConfigurationSection(path);
        return section == null ? List.of() : new ArrayList<>(section.getKeys(false));
    }

    private void market(Player player, int page) {
        List<String> all = offers();
        page = Math.clamp(page, 0, Math.max(0, (all.size() - 1) / PAGE_SIZE));
        int from = page * PAGE_SIZE;
        List<String> shown = List.copyOf(all.subList(from, Math.min(from + PAGE_SIZE, all.size())));
        Inventory inventory = Bukkit.createInventory(null, 54, Component.text("Rynek graczy • " + (page + 1)));
        for (int i = 0; i < shown.size(); i++) {
            String path = "oferty." + shown.get(i);
            ItemStack item = data.getItemStack(path + ".item");
            if (item == null) continue;
            ItemStack icon = item.clone();
            icon.editMeta(meta -> {
                List<Component> lore = new ArrayList<>(meta.lore() == null ? List.of() : meta.lore());
                lore.add(Component.text(data.getString(path + ".nick") + " • " + data.getLong(path + ".cena") + " monet za stos"));
                lore.add(Component.text("Shift + klik — kup lub wycofaj własną ofertę"));
                meta.lore(lore);
            });
            inventory.setItem(i, icon);
        }
        inventory.setItem(45, icon(Material.ARROW, "Poprzednia strona"));
        inventory.setItem(46, icon(Material.OAK_SIGN, "Wystaw trzymany stos: /sklep wystaw <cena>"));
        inventory.setItem(49, icon(Material.GOLD_NUGGET, "Saldo: " + plugin.getBalance(player.getUniqueId()) + " monet"));
        inventory.setItem(48, icon(Material.CHEST, "Odbiór zakupów i wycofanych ofert"));
        inventory.setItem(50, icon(Material.NETHER_STAR, "Oficjalny sklep Krzywego"));
        inventory.setItem(53, icon(Material.ARROW, "Następna strona"));
        show(player, new View(inventory, "rynek", page, shown));
    }

    private void buy(Player player, String key) {
        String path = "oferty." + key;
        var offer = data.getConfigurationSection(path);
        ItemStack item = data.getItemStack(path + ".item");
        if (offer == null || item == null) throw new IllegalArgumentException("Oferta jest już niedostępna.");
        Map<String, Object> snapshot = offer.getValues(false);
        UUID buyer = player.getUniqueId();
        UUID seller = UUID.fromString(offer.getString("gracz"));
        long buyerCoins = plugin.getBalance(buyer);
        long sellerCoins = plugin.getBalance(seller);
        if (!buyer.equals(seller)) {
            long cost = payable(player, offer.getLong("cena"));
            if (sellerCoins > Long.MAX_VALUE - cost) throw new IllegalArgumentException("Nie da się przelać monet sprzedającemu.");
            plugin.setShopBalance(buyer, buyerCoins - cost);
            plugin.setShopBalance(seller, sellerCoins + cost);
        }
        String pickup = personal(player, "odbior." + key);
        data.set(pickup, item);
        data.set(path, null);
        if (!plugin.saveData()) {
            snapshot.forEach((field, value) -> data.set(path + "." + field, value));
            data.set(pickup, null);
            plugin.setShopBalance(buyer, buyerCoins);
            plugin.setShopBalance(seller, sellerCoins);
            throw new IllegalArgumentException("Nie udało się zapisać transakcji.");
        }
        player.sendMessage("Stos czeka w /sklep odbior.");
    }

    String enqueue(Player player, ItemStack item) {
        String id = UUID.randomUUID().toString();
        data.set(personal(player, "odbior." + id), item);
        return id;
    }

    void removeDelivery(Player player, String id) {
        data.set(personal(player, "odbior." + id), null);
    }

    private void mailbox(Player player) {
        String path = personal(player, "odbior");
        List<String> shown = keys(path).stream().limit(PAGE_SIZE).toList();
        Inventory inventory = Bukkit.createInventory(null, 54, Component.text("Odbiór przesyłek"));
        for (int i = 0; i < shown.size(); i++) inventory.setItem(i, data.getItemStack(path + "." + shown.get(i)));
        inventory.setItem(53, icon(Material.ARROW, "Wróć na rynek"));
        show(player, new View(inventory, "odbior", 0, shown));
    }

    private void claim(Player player, String key) {
        String path = personal(player, "odbior." + key);
        ItemStack item = data.getItemStack(path);
        if (item == null) return;
        var original = player.getInventory().getStorageContents();
        ItemStack[] before = java.util.Arrays.stream(original).map(slot -> slot == null ? null : slot.clone()).toArray(ItemStack[]::new);
        if (!player.getInventory().addItem(item.clone()).isEmpty()) {
            player.getInventory().setStorageContents(before);
            throw new IllegalArgumentException("Zrób miejsce w ekwipunku.");
        }
        data.set(path, null);
        if (!plugin.saveData()) {
            data.set(path, item);
            player.getInventory().setStorageContents(before);
            throw new IllegalArgumentException("Nie udało się zapisać odbioru.");
        }
        player.saveData();
    }

    private void special(Player player) {
        Inventory inventory = Bukkit.createInventory(null, 27, Component.text("Oficjalny sklep Krzywego"));
        for (int i = 0; i < SPECIALS.size(); i++) {
            Special entry = SPECIALS.get(i);
            ItemStack preview = specialPreview(entry);
            preview.editMeta(meta -> {
                List<Component> lore = new ArrayList<>(meta.lore() == null ? List.of() : meta.lore());
                lore.add(Component.text("Kup 1 sztukę • " + specialPrice(entry) + " monet"));
                meta.lore(lore);
            });
            inventory.setItem(i + 10, preview);
        }
        inventory.setItem(26, icon(Material.ARROW, "Wróć na rynek"));
        show(player, new View(inventory, "specjalne", 0, List.of()));
    }

    private ItemStack specialPreview(Special entry) {
        var provider = Bukkit.getPluginManager().getPlugin("KrzywyItems");
        if (provider != null && provider.isEnabled() && provider instanceof com.imperatorkrzywy.krzywyitems.KrzywyItems items) {
            try {
                ItemStack preview = items.previewItem(entry.id());
                if (preview != null) return preview;
            } catch (NoSuchMethodError ignored) {
                // Older KrzywyItems versions do not expose previews.
            }
        }
        return icon(entry.icon(), entry.label());
    }

    private long specialPrice(Special entry) {
        return plugin.getConfig().getLong("sklep.specjalne." + entry.id(), entry.cost());
    }

    private void buySpecial(Player player, Special item) {
        if (!Bukkit.getPluginManager().isPluginEnabled("KrzywyItems"))
            throw new IllegalArgumentException("KrzywyItems jest chwilowo niedostępny.");
        long old = plugin.getBalance(player.getUniqueId());
        long cost = payable(player, specialPrice(item));
        plugin.setShopBalance(player.getUniqueId(), old - cost);
        if (!plugin.saveData()) {
            plugin.setShopBalance(player.getUniqueId(), old);
            throw new IllegalArgumentException("Nie udało się zapisać zakupu.");
        }
        if (!Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "krzywyitems:krzywyitems give " + player.getName() + " " + item.id())) {
            plugin.setShopBalance(player.getUniqueId(), old);
            plugin.saveData();
            throw new IllegalArgumentException("Przedmiot jest chwilowo niedostępny.");
        }
        player.sendMessage("Kupiono 1 × " + item.label() + " za " + cost + " monet.");
    }

    private ItemStack icon(Material icon, String name) {
        ItemStack item = new ItemStack(icon);
        item.editMeta(meta -> meta.displayName(Component.text(name)));
        return item;
    }

    private void show(Player player, View view) {
        player.openInventory(view.inventory());
        views.put(player.getUniqueId(), view);
    }

    private boolean editable(View view) {
        return view.type().equals("plecak") || view.type().equals("schowek");
    }

    @EventHandler public void click(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        View view = views.get(player.getUniqueId());
        if (view == null || view.inventory() != event.getView().getTopInventory() || editable(view)) return;
        event.setCancelled(true);
        int slot = event.getRawSlot();
        if (slot < 0 || slot >= view.inventory().getSize() || !event.getClick().isLeftClick()) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (views.get(player.getUniqueId()) != view) return;
            try {
                switch (view.type()) {
                    case "menu-plecak" -> {
                        if (slot == 2 && backpackLevel(player) > 0) openBackpack(player);
                        else if (slot == 4 && backpackLevel(player) < UPGRADE_COST.length) {
                            upgradeBackpack(player);
                            backpackMenu(player);
                        } else if (slot == 6 && backpackLevel(player) > 0) issueBackpack(player);
                    }
                    case "menu-schowek" -> {
                        if (slot == 4) reserve(player);
                    }
                    case "rynek" -> {
                        if (slot < view.offers().size() && event.isShiftClick()) {
                            buy(player, view.offers().get(slot));
                            market(player, view.page());
                        } else if (slot == 45) market(player, view.page() - 1);
                        else if (slot == 48) mailbox(player);
                        else if (slot == 50) special(player);
                        else if (slot == 53) market(player, view.page() + 1);
                    }
                    case "odbior" -> {
                        if (slot < view.offers().size()) {
                            claim(player, view.offers().get(slot));
                            mailbox(player);
                        } else if (slot == 53) market(player, 0);
                    }
                    case "specjalne" -> {
                        if (slot >= 10 && slot < 10 + SPECIALS.size()) buySpecial(player, SPECIALS.get(slot - 10));
                        else if (slot == 26) market(player, 0);
                    }
                }
            } catch (IllegalArgumentException ex) {
                player.sendMessage(ex.getMessage());
            }
        });
    }

    @EventHandler public void drag(InventoryDragEvent event) {
        View view = views.get(event.getWhoClicked().getUniqueId());
        if (view != null && view.inventory() == event.getView().getTopInventory() && !editable(view))
            event.setCancelled(true);
    }

    @EventHandler public void close(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        View view = views.get(player.getUniqueId());
        if (view == null || view.inventory() != event.getInventory()) return;
        views.remove(player.getUniqueId());
        if (editable(view)) saveStorage(player, view);
    }

    private void saveStorage(Player player, View view) {
        for (int i = 0; i < view.inventory().getSize(); i++)
            data.set(personal(player, view.type() + "." + i), view.inventory().getItem(i));
        if (plugin.saveData()) player.saveData();
        else player.sendMessage("Schowek nie zapisał się na dysku. Serwer ponowi zapis.");
    }

    void closeAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            View view = views.remove(player.getUniqueId());
            if (view == null) continue;
            if (editable(view)) saveStorage(player, view);
            player.closeInventory();
        }
    }
}
