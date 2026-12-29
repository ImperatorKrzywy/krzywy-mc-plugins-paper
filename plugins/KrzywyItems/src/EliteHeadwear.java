package com.imperatorkrzywy.krzywyitems;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.command.CommandSender;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

final class EliteHeadwear {
    private static final List<String> IDS = List.of("random", "mitra", "mitra_zlota", "mitra_czerwona", "mitra_fioletowa",
        "kocie_uszka", "weeb_blysk", "weeb_spirale");
    private final KrzywyItems plugin;

    EliteHeadwear(KrzywyItems plugin) { this.plugin = plugin; }

    List<String> choices() { return IDS; }

    boolean give(CommandSender sender, String target, String input) {
        if (!sender.hasPermission("krzywyitems.give")) return true;
        String id = input.toLowerCase(Locale.ROOT);
        if (!IDS.contains(id)) return false;
        var player = Bukkit.getPlayerExact(target);
        if (player == null) {
            sender.sendMessage("Gracz musi być online, żeby odebrać nakrycie.");
            return true;
        }
        var random = ThreadLocalRandom.current();
        if (id.equals("random")) {
            id = switch (random.nextInt(4)) {
                case 0 -> "mitra";
                case 1 -> "kocie_uszka";
                case 2 -> "weeb_blysk";
                default -> "weeb_spirale";
            };
        }
        if (id.equals("mitra")) id = IDS.get(2 + random.nextInt(3));
        ItemStack item = create(id);
        for (ItemStack extra : player.getInventory().addItem(item).values()) {
            player.getWorld().dropItem(player.getLocation(), extra, drop -> drop.setOwner(player.getUniqueId()));
        }
        sender.sendMessage(Component.text("Wydano ").append(item.getItemMeta().displayName()).append(Component.text(" → " + target)));
        return true;
    }

    private ItemStack create(String id) {
        var item = new ItemStack(Material.PAPER);
        var meta = item.getItemMeta();
        meta.setItemModel(new NamespacedKey(plugin, id));
        meta.setMaxStackSize(1);
        var equip = meta.getEquippable();
        equip.setSlot(EquipmentSlot.HEAD);
        equip.setDamageOnHurt(false);
        meta.setEquippable(equip);

        String name;
        List<String> effects = new ArrayList<>();
        switch (id) {
            case "kocie_uszka" -> {
                name = "Kocie uszka Krzywej Korony";
                modifier(meta, Attribute.MOVEMENT_SPEED, .25, AttributeModifier.Operation.MULTIPLY_SCALAR_1);
                modifier(meta, Attribute.SAFE_FALL_DISTANCE, 8, AttributeModifier.Operation.ADD_NUMBER);
                effects.add("+25% szybkości · +8 bloków bezpiecznego spadania");
            }
            case "weeb_blysk" -> {
                name = "Weeb okulary • Błysk";
                modifier(meta, Attribute.ATTACK_DAMAGE, 5, AttributeModifier.Operation.ADD_NUMBER);
                modifier(meta, Attribute.ATTACK_SPEED, .6, AttributeModifier.Operation.ADD_NUMBER);
                effects.add("+5 obrażeń · +0,6 szybkości ataku");
            }
            case "weeb_spirale" -> {
                name = "Weeb okulary • Spirale";
                modifier(meta, Attribute.BLOCK_BREAK_SPEED, .60, AttributeModifier.Operation.MULTIPLY_SCALAR_1);
                modifier(meta, Attribute.BLOCK_INTERACTION_RANGE, 1, AttributeModifier.Operation.ADD_NUMBER);
                effects.add("+60% prędkości kopania · +1 blok zasięgu");
            }
            default -> {
                name = switch (id) {
                    case "mitra_czerwona" -> "Mitra Pretiosa • Karmazyn";
                    case "mitra_fioletowa" -> "Mitra Pretiosa • Purpura";
                    default -> "Mitra Pretiosa • Złoto";
                };
                modifier(meta, Attribute.MAX_HEALTH, 8, AttributeModifier.Operation.ADD_NUMBER);
                modifier(meta, Attribute.ARMOR, 3, AttributeModifier.Operation.ADD_NUMBER);
                effects.add("+4 serca maksymalnego zdrowia · +3 pancerza");
            }
        }
        meta.displayName(Component.text(name, NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        meta.lore(effects.stream().map(text -> Component.text(text, NamedTextColor.GRAY)
            .decoration(TextDecoration.ITALIC, false)).toList());
        item.setItemMeta(meta);
        return item;
    }

    private void modifier(ItemMeta meta, Attribute attribute, double amount, AttributeModifier.Operation operation) {
        String key = "elite/" + org.bukkit.Registry.ATTRIBUTE.getKey(attribute).getKey();
        meta.addAttributeModifier(attribute, new AttributeModifier(new NamespacedKey(plugin, key),
            amount, operation, EquipmentSlotGroup.HEAD));
    }
}
