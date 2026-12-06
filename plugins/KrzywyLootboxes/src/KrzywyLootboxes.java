package pl.krzywy.loot;

import java.util.*;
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
    private NamespacedKey token;

    @Override public void onEnable() {
        saveDefaultConfig();
        token = new NamespacedKey(this, "box");
        try {
            loadBoxes();
            getServer().getPluginManager().registerEvents(this, this);
        } catch (IllegalArgumentException ex) {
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
            boxes.forEach((id, box) -> sender.sendMessage(id + " — " + box.price()));
            sender.sendMessage("/lootbox otworz <typ>");
            if (sender.hasPermission("krzywylootboxes.give")) sender.sendMessage("/lootbox daj <gracz> <typ> [ilość]");
            return true;
        }
        try {
            if (args.length == 2 && args[0].equalsIgnoreCase("otworz") && sender instanceof Player player) {
                open(player, args[1].toLowerCase(Locale.ROOT));
            } else if ((args.length == 3 || args.length == 4) && args[0].equalsIgnoreCase("daj")
                && sender.hasPermission("krzywylootboxes.give")) {
                Player player = Bukkit.getPlayerExact(args[1]);
                if (player == null) throw new IllegalArgumentException("Gracz musi być online.");
                String id = args[2].toLowerCase(Locale.ROOT);
                if (box(id).payment != Payment.TOKEN) throw new IllegalArgumentException("Ten typ kupuje się przez /lootbox otworz.");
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
        meta.displayName(Component.text("Lootbox — " + id));
        meta.lore(List.of(Component.text("/lootbox otworz " + id)));
        meta.getPersistentDataContainer().set(token, PersistentDataType.STRING, id);
        item.setItemMeta(meta);
        return item;
    }

    @org.bukkit.event.EventHandler
    public void onPlace(org.bukkit.event.block.BlockPlaceEvent event) {
        if (hasToken(event.getItemInHand(), null)) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("Otwórz skrzynkę przez /lootbox otworz <typ>.");
        }
    }

    private boolean hasToken(ItemStack item, String id) {
        if (item == null || item.getType() != Material.CHEST || !item.hasItemMeta()) return false;
        String tagged = item.getItemMeta().getPersistentDataContainer().get(token, PersistentDataType.STRING);
        return tagged != null && (id == null || id.equals(tagged));
    }

    private void open(Player player, String id) {
        Box box = box(id);
        if (box.payment == Payment.LEVELS) {
            if (player.getLevel() < box.cost) throw new IllegalArgumentException("Potrzebujesz " + box.price() + ".");
            player.giveExpLevels(-box.cost);
        } else if (box.payment == Payment.ITEM || box.payment == Payment.TOKEN) {
            var inventory = player.getInventory();
            ItemStack[] slots = inventory.getStorageContents();
            int remaining = box.cost;
            for (int i = 0; i < slots.length && remaining > 0; i++) {
                ItemStack slot = slots[i];
                boolean match = box.payment == Payment.TOKEN ? hasToken(slot, id)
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
            if (remaining > 0) throw new IllegalArgumentException("Potrzebujesz: " + box.price() + ".");
            inventory.setStorageContents(slots);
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
        player.sendMessage("🎁 " + id + " — " + summary);
    }

    private void deliver(Player player, ItemStack item) {
        for (ItemStack extra : player.getInventory().addItem(item).values()) {
            player.getWorld().dropItem(player.getLocation(), extra, drop -> drop.setOwner(player.getUniqueId()));
        }
    }
}
