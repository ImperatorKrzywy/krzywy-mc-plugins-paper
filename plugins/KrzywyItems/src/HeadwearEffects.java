package com.imperatorkrzywy.krzywyitems;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Light;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.persistence.PersistentDataType;

final class HeadwearEffects implements Listener {
    private static final Map<Material, Material> ORES = Map.ofEntries(
        Map.entry(Material.COAL_ORE, Material.COAL), Map.entry(Material.DEEPSLATE_COAL_ORE, Material.COAL),
        Map.entry(Material.IRON_ORE, Material.RAW_IRON), Map.entry(Material.DEEPSLATE_IRON_ORE, Material.RAW_IRON),
        Map.entry(Material.GOLD_ORE, Material.RAW_GOLD), Map.entry(Material.DEEPSLATE_GOLD_ORE, Material.RAW_GOLD),
        Map.entry(Material.COPPER_ORE, Material.RAW_COPPER), Map.entry(Material.DEEPSLATE_COPPER_ORE, Material.RAW_COPPER),
        Map.entry(Material.LAPIS_ORE, Material.LAPIS_LAZULI), Map.entry(Material.DEEPSLATE_LAPIS_ORE, Material.LAPIS_LAZULI),
        Map.entry(Material.REDSTONE_ORE, Material.REDSTONE), Map.entry(Material.DEEPSLATE_REDSTONE_ORE, Material.REDSTONE),
        Map.entry(Material.DIAMOND_ORE, Material.DIAMOND), Map.entry(Material.DEEPSLATE_DIAMOND_ORE, Material.DIAMOND),
        Map.entry(Material.EMERALD_ORE, Material.EMERALD), Map.entry(Material.DEEPSLATE_EMERALD_ORE, Material.EMERALD),
        Map.entry(Material.NETHER_QUARTZ_ORE, Material.QUARTZ), Map.entry(Material.NETHER_GOLD_ORE, Material.GOLD_NUGGET));

    private final KrzywyItems plugin;
    private final NamespacedKey hatKey;
    private final NamespacedKey lightsKey;
    private final Map<Block, Material> lights = new HashMap<>();

    HeadwearEffects(KrzywyItems plugin) {
        this.plugin = plugin;
        hatKey = new NamespacedKey(plugin, "elite_headwear");
        lightsKey = new NamespacedKey(plugin, "headwear_light_blocks");
    }

    void enable() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (var world : Bukkit.getWorlds())
            for (Chunk chunk : world.getLoadedChunks()) clean(chunk);
        Bukkit.getScheduler().runTaskTimer(plugin, this::updateLights, 10L, 10L);
    }

    void disable() {
        for (Block block : new ArrayList<>(lights.keySet())) remove(block);
    }

    private boolean wearer(Player player, String id) {
        if (player.getGameMode() != org.bukkit.GameMode.SURVIVAL) return false;
        var helmet = player.getInventory().getHelmet();
        return helmet != null && helmet.hasItemMeta()
            && id.equals(helmet.getItemMeta().getPersistentDataContainer().get(hatKey, PersistentDataType.STRING));
    }

    private void updateLights() {
        Set<Block> wanted = new HashSet<>();
        boolean enabled = plugin.getConfig().getBoolean("headwear.dynamic-light", true);
        for (Player player : Bukkit.getOnlinePlayers()) {
            plugin.refreshHeadwear(player);
            if (enabled) {
                if (!wearer(player, "weeb_blysk")) continue;
                Location eye = player.getEyeLocation();
                Block block = eye.getBlock();
                if (block.isLiquid() || (!block.getType().isAir() && !lights.containsKey(block))) continue;
                wanted.add(block);
                if (!lights.containsKey(block)) {
                    Material original = block.getType();
                    remember(block, original, true);
                    Light data = (Light) Material.LIGHT.createBlockData();
                    data.setLevel(15);
                    block.setBlockData(data, false);
                    lights.put(block, original);
                }
            }
        }
        for (Block block : new ArrayList<>(lights.keySet()))
            if (!wanted.contains(block) || block.getType() != Material.LIGHT) remove(block);
    }

    private void remember(Block block, Material original, boolean add) {
        var data = block.getChunk().getPersistentDataContainer();
        String key = block.getX() + "," + block.getY() + "," + block.getZ() + "," + original.name();
        String saved = data.getOrDefault(lightsKey, PersistentDataType.STRING, "");
        Set<String> entries = new HashSet<>(java.util.Arrays.asList(saved.split("\n")));
        entries.remove("");
        if (add) entries.add(key);
        else entries.remove(key);
        if (entries.isEmpty()) data.remove(lightsKey);
        else data.set(lightsKey, PersistentDataType.STRING, String.join("\n", entries));
    }

    private void remove(Block block) {
        Material original = lights.remove(block);
        if (!block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)) return;
        if (block.getType() == Material.LIGHT) block.setType(original, false);
        remember(block, original, false);
    }

    private void clean(Chunk chunk) {
        var data = chunk.getPersistentDataContainer();
        String saved = data.get(lightsKey, PersistentDataType.STRING);
        if (saved == null) return;
        for (String line : saved.split("\n")) {
            String[] parts = line.split(",");
            if (parts.length != 4) continue;
            try {
                int x = Integer.parseInt(parts[0]), y = Integer.parseInt(parts[1]), z = Integer.parseInt(parts[2]);
                Material type = Material.matchMaterial(parts[3]);
                if (x >> 4 != chunk.getX() || z >> 4 != chunk.getZ() || type == null || !type.isAir()
                    || y < chunk.getWorld().getMinHeight() || y >= chunk.getWorld().getMaxHeight()) continue;
                Block block = chunk.getBlock(x & 15, y, z & 15);
                if (block.getType() == Material.LIGHT) block.setType(type, false);
            } catch (NumberFormatException ignored) {
                // A malformed saved coordinate cannot identify a block.
            }
        }
        data.remove(lightsKey);
    }

    @EventHandler public void load(ChunkLoadEvent event) { clean(event.getChunk()); }

    @EventHandler(ignoreCancelled = true) public void unload(ChunkUnloadEvent event) {
        Chunk chunk = event.getChunk();
        for (Block block : new ArrayList<>(lights.keySet())) {
            if (block.getWorld() == chunk.getWorld() && block.getX() >> 4 == chunk.getX()
                && block.getZ() >> 4 == chunk.getZ()) remove(block);
        }
    }

    private record DropKey(java.util.UUID player, Block block) {}
    private record BonusDrop(Material type, int amount) {}
    private final Map<DropKey, BonusDrop> pendingDrops = new HashMap<>();

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void calculateFortune(org.bukkit.event.block.BlockBreakEvent event) {
        Player player = event.getPlayer();
        Block block = event.getBlock();
        Material drop = ORES.get(block.getType());
        if (!event.isDropItems() || drop == null || !wearer(player, "weeb_spirale")) return;
        var tool = player.getInventory().getItemInMainHand();
        if (!tool.getType().name().endsWith("_PICKAXE") || tool.containsEnchantment(Enchantment.SILK_TOUCH)) return;
        int glasses = 2 + Math.floorMod(player.getWorld().getFullTime() / 6000L, 3);
        int combined = Math.min(255, tool.getEnchantmentLevel(Enchantment.FORTUNE) + glasses);
        var virtual = tool.clone();
        virtual.addUnsafeEnchantment(Enchantment.FORTUNE, combined);
        int amount = block.getDrops(virtual, player).stream()
            .filter(item -> item.getType() == drop && !item.hasItemMeta())
            .mapToInt(org.bukkit.inventory.ItemStack::getAmount).sum();
        if (amount <= 0) return;
        var key = new DropKey(player.getUniqueId(), block);
        var result = new BonusDrop(drop, amount);
        pendingDrops.put(key, result);
        Bukkit.getScheduler().runTask(plugin, () -> pendingDrops.remove(key, result));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void fortune(BlockDropItemEvent event) {
        var key = new DropKey(event.getPlayer().getUniqueId(), event.getBlock());
        BonusDrop result = pendingDrops.remove(key);
        if (result == null || ORES.get(event.getBlockState().getType()) != result.type) return;
        var drops = event.getItems();
        var vanilla = drops.stream().filter(entity -> entity.getItemStack().getType() == result.type
            && !entity.getItemStack().hasItemMeta()).toList();
        if (vanilla.isEmpty()) return;
        int remaining = Math.min(result.amount, vanilla.size() * result.type.getMaxStackSize());
        for (var entity : vanilla) {
            if (remaining <= 0) {
                drops.remove(entity);
                continue;
            }
            var item = entity.getItemStack();
            int amount = Math.min(remaining, item.getMaxStackSize());
            item.setAmount(amount);
            entity.setItemStack(item);
            remaining -= amount;
        }
    }
}
