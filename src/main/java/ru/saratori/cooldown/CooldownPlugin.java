package ru.saratori.cooldown;

import com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Кулдауны на любые предметы. */
public class CooldownPlugin extends JavaPlugin implements Listener {

    static final List<String> MODES = List.of("use", "attack", "shoot", "consume");

    private final Map<String, Long> until = new HashMap<>();
    private Menu menu;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        menu = new Menu(this);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(menu, this);
    }

    /** Кулдаун задаётся на тип: все булавы, все жемчуги и так далее. */
    static String keyOf(ItemStack item) {
        return item.getType().getKey().toString();
    }

    static String autoMode(Material type) {
        String name = type.name();
        if (type.isEdible() || type == Material.POTION || type == Material.MILK_BUCKET
                || type == Material.TOTEM_OF_UNDYING) return "consume";
        if (name.endsWith("_SWORD") || name.endsWith("_AXE") || name.endsWith("_SPEAR")
                || type == Material.MACE) return "attack";
        if (List.of("ENDER_PEARL", "SNOWBALL", "EGG", "BOW", "CROSSBOW", "TRIDENT", "WIND_CHARGE",
                "EXPERIENCE_BOTTLE", "SPLASH_POTION", "LINGERING_POTION").contains(name)) return "shoot";
        return "use";
    }

    ConfigurationSection items() {
        ConfigurationSection section = getConfig().getConfigurationSection("items");
        return section != null ? section : getConfig().createSection("items");
    }

    void set(String key, int seconds, String mode, ItemStack icon) {
        ConfigurationSection section = items();
        section.set(key + ".seconds", Math.max(1, seconds));
        section.set(key + ".when", mode);
        if (icon != null) section.set(key + ".icon", icon.asOne());
        saveConfig();
    }

    /** true: кулдаун общий, один игрок запускает его сразу для всех. */
    private boolean shared() {
        return getConfig().getBoolean("shared", true);
    }

    private String owner(Player player, String key) {
        return (shared() ? "*" : player.getUniqueId().toString()) + "|" + key;
    }

    // Белая анимация на всех предметах этого типа у игрока (и на тех, у кого своя модель)
    private void show(Player player, Material type, int ticks) {
        player.setCooldown(type, ticks);
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && item.getType() == type) player.setCooldown(item.asOne(), ticks);
        }
    }

    void remove(String key) {
        until.keySet().removeIf(entry -> entry.endsWith("|" + key));
        Material type = Material.matchMaterial(key);
        if (type != null) {
            for (Player player : getServer().getOnlinePlayers()) show(player, type, 0);
        }
        items().set(key, null);
        saveConfig();
    }

    /** true, если действие сейчас запрещено кулдауном. */
    private boolean blocked(Player player, ItemStack item, String mode) {
        if (item == null || item.isEmpty()) return false;
        String key = keyOf(item);
        if (!mode.equals(items().getString(key + ".when"))) return false;
        long left = until.getOrDefault(owner(player, key), 0L) - System.currentTimeMillis();
        if (left <= 0) return false;
        String text = getConfig().getString("message", "Перезарядка: %s с");
        player.sendActionBar(Component.text(text.replace("%s", String.valueOf(left / 1000 + 1)), NamedTextColor.RED));
        return true;
    }

    private void start(Player player, ItemStack item, String mode) {
        if (item == null || item.isEmpty()) return;
        String key = keyOf(item);
        if (!mode.equals(items().getString(key + ".when"))) return;
        int seconds = items().getInt(key + ".seconds");
        until.put(owner(player, key), System.currentTimeMillis() + seconds * 1000L);
        Material type = item.getType();
        // На следующем тике, иначе игра отменит само действие, запустившее кулдаун
        getServer().getScheduler().runTask(this, () -> {
            if (!shared()) show(player, type, seconds * 20);
            else for (Player other : getServer().getOnlinePlayers()) show(other, type, seconds * 20);
        });
    }

    // Зашедший во время перезарядки тоже видит её
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        for (String key : items().getKeys(false)) {
            long left = until.getOrDefault(owner(player, key), 0L) - System.currentTimeMillis();
            Material type = Material.matchMaterial(key);
            if (type != null && left > 0) show(player, type, (int) (left / 50));
        }
    }

    private static boolean rightClick(PlayerInteractEvent event) {
        return event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.RIGHT_CLICK_BLOCK;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void checkUse(PlayerInteractEvent event) {
        if (rightClick(event) && blocked(event.getPlayer(), event.getItem(), "use")) {
            // Сундуки и двери открываются, запрещён только сам предмет
            event.setUseItemInHand(Event.Result.DENY);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void afterUse(PlayerInteractEvent event) {
        if (rightClick(event) && event.useItemInHand() != Event.Result.DENY) {
            start(event.getPlayer(), event.getItem(), "use");
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onAttack(PrePlayerAttackEntityEvent event) {
        Player player = event.getPlayer();
        ItemStack item = player.getInventory().getItemInMainHand();
        if (blocked(player, item, "attack")) event.setCancelled(true);
        else if (event.willAttack()) start(player, item, "attack");
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onLaunch(PlayerLaunchProjectileEvent event) {
        if (blocked(event.getPlayer(), event.getItemStack(), "shoot")) event.setCancelled(true);
        else start(event.getPlayer(), event.getItemStack(), "shoot");
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBow(EntityShootBowEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (blocked(player, event.getBow(), "shoot")) event.setCancelled(true);
        else start(player, event.getBow(), "shoot");
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        if (blocked(event.getPlayer(), event.getItem(), "consume")) event.setCancelled(true);
        else start(event.getPlayer(), event.getItem(), "consume");
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onTotem(EntityResurrectEvent event) {
        EquipmentSlot hand = event.getHand();
        if (!(event.getEntity() instanceof Player player) || hand == null) return;
        ItemStack totem = player.getInventory().getItem(hand);
        if (blocked(player, totem, "consume")) event.setCancelled(true);
        else start(player, totem, "consume");
    }

    private void say(CommandSender sender, String text) {
        sender.sendMessage(Component.text(text));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("itemcooldown.admin")) {
            say(sender, "Только для администраторов");
            return true;
        }
        String sub = args.length == 0 ? "gui" : args[0].toLowerCase();
        switch (sub) {
            case "gui" -> {
                if (sender instanceof Player player) menu.open(player, 0);
                else say(sender, "Меню доступно только в игре");
            }
            case "list" -> {
                for (String key : items().getKeys(false)) {
                    say(sender, key + ": " + items().getInt(key + ".seconds") + " с (" + items().getString(key + ".when") + ")");
                }
                say(sender, "Всего: " + items().getKeys(false).size());
            }
            case "reload" -> {
                reloadConfig();
                say(sender, "Конфиг перезагружен");
            }
            case "set" -> setCommand(sender, args);
            case "remove" -> {
                String key = args.length > 1 ? fullKey(args[1]) : handKey(sender);
                if (key == null || !items().contains(key)) say(sender, "Для этого предмета кулдауна нет");
                else {
                    remove(key);
                    say(sender, "Убрано: " + key);
                }
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    // /cd set <секунды> [режим]  или  /cd set <предмет> <секунды> [режим]
    private void setCommand(CommandSender sender, String[] args) {
        if (args.length < 2) {
            say(sender, "/cd set <секунды> [режим] или /cd set <предмет> <секунды> [режим]");
            return;
        }
        boolean fromHand = args[1].matches("\\d{1,6}");
        int index = fromHand ? 1 : 2;
        if (args.length <= index || !args[index].matches("\\d{1,6}")) {
            say(sender, "Укажите число секунд");
            return;
        }
        String key;
        ItemStack icon = null;
        Material type = null;
        if (fromHand) {
            key = handKey(sender);
            if (key == null) {
                say(sender, "Возьмите предмет в руку");
                return;
            }
            icon = ((Player) sender).getInventory().getItemInMainHand();
            type = icon.getType();
        } else {
            key = fullKey(args[1]);
            type = Material.matchMaterial(key);
            if (type != null && type.isItem() && !type.isAir()) {
                icon = new ItemStack(type);
                key = type.getKey().toString();
            } else {
                say(sender, "Нет такого предмета: " + args[1]);
                return;
            }
        }
        String mode = args.length > index + 1 ? args[index + 1].toLowerCase()
                : type != null ? autoMode(type) : "use";
        if (!MODES.contains(mode)) {
            say(sender, "Режимы: " + String.join(", ", MODES));
            return;
        }
        set(key, Integer.parseInt(args[index]), mode, icon);
        say(sender, key + ": " + args[index] + " с (" + mode + ")");
    }

    private String handKey(CommandSender sender) {
        if (!(sender instanceof Player player)) return null;
        ItemStack item = player.getInventory().getItemInMainHand();
        return item.isEmpty() ? null : keyOf(item);
    }

    private String fullKey(String text) {
        NamespacedKey key = NamespacedKey.fromString(text.toLowerCase());
        return key == null ? "minecraft:" + text.toLowerCase() : key.toString();
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> options = new ArrayList<>();
        if (args.length == 1) options.addAll(List.of("gui", "set", "remove", "list", "reload"));
        else if (args.length == 2 && args[0].equalsIgnoreCase("remove")) options.addAll(items().getKeys(false));
        else if (args.length == 2 && args[0].equalsIgnoreCase("set")) {
            for (Material type : Material.values()) {
                if (type.isItem() && !type.isLegacy()) options.add(type.getKey().getKey());
            }
        } else if (args.length >= 3 && args[0].equalsIgnoreCase("set")) options.addAll(MODES);
        String typed = args[args.length - 1].toLowerCase();
        return options.stream().filter(o -> o.startsWith(typed)).limit(50).toList();
    }
}
