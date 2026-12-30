package ru.saratori.cooldown;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

class Menu implements Listener {

    private static final int PAGE = 45;

    private static class Holder implements InventoryHolder {
        final int page;
        final List<String> keys;
        Inventory inventory;

        Holder(int page, List<String> keys) {
            this.page = page;
            this.keys = keys;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final CooldownPlugin plugin;

    Menu(CooldownPlugin plugin) {
        this.plugin = plugin;
    }

    void open(Player player, int page) {
        Holder holder = new Holder(page, new ArrayList<>(plugin.items().getKeys(false)));
        holder.inventory = Bukkit.createInventory(holder, 54, Component.text("Кулдауны предметов"));
        for (int i = 0; i < PAGE && page * PAGE + i < holder.keys.size(); i++) {
            holder.inventory.setItem(i, entry(holder.keys.get(page * PAGE + i)));
        }
        if (page > 0) holder.inventory.setItem(45, button(Material.ARROW, "Назад"));
        if ((page + 1) * PAGE < holder.keys.size()) holder.inventory.setItem(53, button(Material.ARROW, "Дальше"));
        holder.inventory.setItem(49, button(Material.BOOK, "Как пользоваться",
                "Добавить: кликните по предмету в своём инвентаре",
                "ЛКМ: +1 с, ПКМ: -1 с", "Shift + клик: по 10 с",
                "Q: сменить режим", "Ctrl + Q или F: удалить"));
        player.openInventory(holder.inventory);
    }

    private ItemStack entry(String key) {
        ItemStack icon = plugin.items().getItemStack(key + ".icon");
        ItemStack item = icon != null ? icon.clone() : new ItemStack(Material.PAPER);
        ItemMeta meta = item.getItemMeta();
        String mode = plugin.items().getString(key + ".when", "use");
        String modeName = switch (mode) {
            case "attack" -> "удар (ЛКМ по цели)";
            case "shoot" -> "бросок или выстрел";
            case "consume" -> "еда, зелье, тотем";
            default -> "использование (ПКМ)";
        };
        meta.lore(Arrays.asList(
                line("Кулдаун: " + plugin.items().getInt(key + ".seconds") + " с"),
                line("Когда: " + modeName),
                line(key)));
        item.setItemMeta(meta);
        return item;
    }

    private static Component line(String text) {
        return Component.text(text, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false);
    }

    private ItemStack button(Material type, String name, String... lore) {
        ItemStack item = new ItemStack(type);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(name).decoration(TextDecoration.ITALIC, false));
        meta.lore(Arrays.stream(lore).map(Menu::line).toList());
        item.setItemMeta(meta);
        return item;
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player) || !player.hasPermission("itemcooldown.admin")) return;

        ClickType click = event.getClick();
        int slot = event.getRawSlot();
        int page = holder.page;

        if (slot >= 54) {
            ItemStack item = event.getCurrentItem();
            if (item == null || item.isEmpty()) return;
            String key = CooldownPlugin.keyOf(item);
            if (!plugin.items().contains(key)) {
                plugin.set(key, plugin.getConfig().getInt("default-seconds", 5),
                        CooldownPlugin.autoMode(item.getType()), item);
            }
        } else if (slot == 45 && page > 0) {
            page--;
        } else if (slot == 53 && (page + 1) * PAGE < holder.keys.size()) {
            page++;
        } else if (slot >= 0 && slot < PAGE && page * PAGE + slot < holder.keys.size()) {
            String key = holder.keys.get(page * PAGE + slot);
            if (!plugin.items().contains(key)) return;
            int seconds = plugin.items().getInt(key + ".seconds");
            String mode = plugin.items().getString(key + ".when", "use");
            if (click == ClickType.CONTROL_DROP) {
                plugin.remove(key);
            } else if (click == ClickType.DROP) {
                List<String> modes = CooldownPlugin.MODES;
                plugin.set(key, seconds, modes.get((modes.indexOf(mode) + 1) % modes.size()), null);
            } else if (click == ClickType.SHIFT_LEFT) {
                plugin.set(key, seconds + 10, mode, null);
            } else if (click == ClickType.SHIFT_RIGHT) {
                plugin.set(key, seconds - 10, mode, null);
            } else if (click == ClickType.LEFT) {
                plugin.set(key, seconds + 1, mode, null);
            } else if (click == ClickType.RIGHT) {
                plugin.set(key, seconds - 1, mode, null);
            } else if (click == ClickType.SWAP_OFFHAND) {
                plugin.remove(key);
            } else {
                return;
            }
        } else {
            return;
        }
        int target = page;
        Bukkit.getScheduler().runTask(plugin, () -> open(player, target));
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder) event.setCancelled(true);
    }
}
