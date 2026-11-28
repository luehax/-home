package com.strudsen.homes;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.util.*;

public class StrudsHomes extends JavaPlugin implements CommandExecutor, Listener {

    private static final int MAX_HOMES = 10;
    private static final String MAIN_GUI_TITLE = "Your Homes";
    private static final String EDIT_GUI_TITLE = "Customize Home";
    private static final String ICON_GUI_TITLE = "Select Home Icon";

    private File file;
    private YamlConfiguration config;
    private final Map<UUID, List<HomeData>> playerHomes = new HashMap<>();
    private final Map<UUID, UUID> awaitingRename = new HashMap<>();

    private NamespacedKey actionKey;
    private NamespacedKey homeIdKey;

    @Override
    public void onEnable() {
        this.actionKey = new NamespacedKey(this, "gui_action");
        this.homeIdKey = new NamespacedKey(this, "home_id");
        this.file = new File(getDataFolder(), "homes.yml");
        loadAll();

        if (getCommand("home") != null) {
            getCommand("home").setExecutor(this);
        }
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("StrudsHomes enabled!");
    }

    @Override
    public void onDisable() {
        saveAll();
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only players can use /home.", NamedTextColor.RED));
            return true;
        }
        openMainGUI(player);
        return true;
    }

    private void openMainGUI(Player player) {
        List<HomeData> homes = getHomes(player.getUniqueId());
        Inventory inv = Bukkit.createInventory(null, 27, Component.text(MAIN_GUI_TITLE + " (" + homes.size() + "/" + MAX_HOMES + ")"));

        ItemStack filler = createItem(Material.GRAY_STAINED_GLASS_PANE, " ", List.of(), null, null);
        for (int i = 0; i < 27; i++) inv.setItem(i, filler);

        int[] homeSlots = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21};
        for (int i = 0; i < homes.size(); i++) {
            HomeData home = homes.get(i);
            List<Component> lore = List.of(
                    Component.text("World: ", NamedTextColor.GRAY).append(Component.text(home.worldName, NamedTextColor.WHITE)),
                    Component.text(String.format("XYZ: %.1f, %.1f, %.1f", home.x, home.y, home.z), NamedTextColor.GRAY),
                    Component.empty(),
                    Component.text("Left-Click: ", NamedTextColor.GREEN).append(Component.text("Teleport", NamedTextColor.WHITE)),
                    Component.text("Right-Click: ", NamedTextColor.AQUA).append(Component.text("Rename / Icon / Delete", NamedTextColor.WHITE))
            );
            inv.setItem(homeSlots[i], createItem(home.icon, home.name, lore, "HOME_ITEM", home.id.toString()));
        }

        if (homes.size() < MAX_HOMES) {
            List<Component> newLore = List.of(
                    Component.text("Sets a home right where you stand.", NamedTextColor.GRAY),
                    Component.text("Then rename it & pick any icon!", NamedTextColor.YELLOW),
                    Component.empty(),
                    Component.text("Remaining slots: " + (MAX_HOMES - homes.size()), NamedTextColor.GREEN)
            );
            inv.setItem(24, createItem(Material.EMERALD_BLOCK, "+ New Home", newLore, "NEW_HOME", null));
        } else {
            List<Component> fullLore = List.of(
                    Component.text("You have reached the 10-home limit.", NamedTextColor.RED),
                    Component.text("Right-click an existing home to delete it.", NamedTextColor.GRAY)
            );
            inv.setItem(24, createItem(Material.BARRIER, "Home Limit Reached (10/10)", fullLore, "NONE", null));
        }
        player.openInventory(inv);
    }

    private void openEditGUI(Player player, HomeData home) {
        Inventory inv = Bukkit.createInventory(null, 27, Component.text(EDIT_GUI_TITLE + ": " + home.name));
        ItemStack filler = createItem(Material.BLACK_STAINED_GLASS_PANE, " ", List.of(), null, null);
        for (int i = 0; i < 27; i++) inv.setItem(i, filler);

        inv.setItem(10, createItem(Material.ENDER_PEARL, "Teleport Now",
                List.of(Component.text("Click to warp to " + home.name, NamedTextColor.GRAY)), "TELEPORT_HOME", home.id.toString()));

        inv.setItem(12, createItem(Material.NAME_TAG, "Rename Home",
                List.of(Component.text("Current: ", NamedTextColor.GRAY).append(Component.text(home.name, NamedTextColor.GOLD)),
                        Component.text("Click to type a new name in chat.", NamedTextColor.YELLOW)), "RENAME_HOME", home.id.toString()));

        inv.setItem(14, createItem(home.icon, "Change Icon",
                List.of(Component.text("Click with ANY item on your cursor", NamedTextColor.GREEN),
                        Component.text("to set that item as your home icon!", NamedTextColor.GREEN),
                        Component.empty(),
                        Component.text("Or click with an empty cursor to", NamedTextColor.GRAY),
                        Component.text("browse the icon picker menu.", NamedTextColor.AQUA)), "CHANGE_ICON", home.id.toString()));

        inv.setItem(16, createItem(Material.TNT, "Delete Home",
                List.of(Component.text("Permanently removes this home.", NamedTextColor.RED)), "DELETE_HOME", home.id.toString()));

        inv.setItem(22, createItem(Material.ARROW, "Back to Homes",
                List.of(Component.text("Return to your home list.", NamedTextColor.GRAY)), "BACK_MAIN", null));

        player.openInventory(inv);
    }

    private void openIconPickerGUI(Player player, HomeData home, int page) {
        List<Material> validIcons = new ArrayList<>();
        for (Material mat : Material.values()) {
            if (mat.isItem() && !mat.isAir() && !mat.isLegacy()) validIcons.add(mat);
        }

        int itemsPerPage = 45;
        int maxPages = Math.max(1, (int) Math.ceil((double) validIcons.size() / itemsPerPage));
        int safePage = Math.max(0, Math.min(page, maxPages - 1));

        Inventory inv = Bukkit.createInventory(null, 54, Component.text(ICON_GUI_TITLE + " (" + (safePage + 1) + "/" + maxPages + ")"));
        int start = safePage * itemsPerPage;
        int end = Math.min(start + itemsPerPage, validIcons.size());

        for (int i = start; i < end; i++) {
            Material mat = validIcons.get(i);
            inv.setItem(i - start, createItem(mat, formatMaterialName(mat),
                    List.of(Component.text("Click to set as home icon", NamedTextColor.GREEN)), "PICK_ICON", home.id.toString()));
        }

        ItemStack filler = createItem(Material.GRAY_STAINED_GLASS_PANE, " ", List.of(), null, null);
        for (int i = 45; i < 54; i++) inv.setItem(i, filler);

        if (safePage > 0) inv.setItem(45, createItem(Material.ARROW, "Previous Page", List.of(), "ICON_PAGE_" + (safePage - 1), home.id.toString()));
        inv.setItem(49, createItem(Material.BARRIER, "Back to Customize", List.of(), "OPEN_EDIT", home.id.toString()));
        if (safePage < maxPages - 1) inv.setItem(53, createItem(Material.ARROW, "Next Page", List.of(), "ICON_PAGE_" + (safePage + 1), home.id.toString()));

        player.openInventory(inv);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;

        String title = PlainTextComponentSerializer.plainText().serialize(event.getView().title());
        if (!title.startsWith(MAIN_GUI_TITLE) && !title.startsWith(EDIT_GUI_TITLE) && !title.startsWith(ICON_GUI_TITLE)) return;

        if (event.getClickedInventory() != null && event.getClickedInventory().equals(player.getInventory())) return;
        event.setCancelled(true);

        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR || !clicked.hasItemMeta()) return;

        PersistentDataContainer pdc = clicked.getItemMeta().getPersistentDataContainer();
        String action = pdc.get(actionKey, PersistentDataType.STRING);
        if (action == null) return;

        String homeIdRaw = pdc.get(homeIdKey, PersistentDataType.STRING);
        UUID homeId = (homeIdRaw != null) ? UUID.fromString(homeIdRaw) : null;

        switch (action) {
            case "NEW_HOME" -> {
                List<HomeData> homes = getHomes(player.getUniqueId());
                if (homes.size() >= MAX_HOMES) {
                    player.sendMessage(Component.text("You already have 10 homes!", NamedTextColor.RED));
                    player.closeInventory();
                    return;
                }
                HomeData created = new HomeData(UUID.randomUUID(), "Home #" + (homes.size() + 1), Material.RED_BED, player.getLocation());
                homes.add(created);
                saveAll();
                player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.2f);
                player.sendMessage(Component.text("Home set at your location! Customize its name and icon below.", NamedTextColor.GREEN));
                openEditGUI(player, created);
            }
            case "HOME_ITEM" -> {
                HomeData home = getHomeById(player.getUniqueId(), homeId);
                if (home == null) return;
                if (event.getClick() == ClickType.RIGHT || event.getClick() == ClickType.SHIFT_RIGHT) openEditGUI(player, home);
                else teleportPlayer(player, home);
            }
            case "TELEPORT_HOME" -> {
                HomeData home = getHomeById(player.getUniqueId(), homeId);
                if (home != null) teleportPlayer(player, home);
            }
            case "RENAME_HOME" -> {
                if (homeId == null) return;
                awaitingRename.put(player.getUniqueId(), homeId);
                player.closeInventory();
                player.sendMessage(Component.text("Type the new name for your home in chat (or type 'cancel'):", NamedTextColor.YELLOW));
            }
            case "CHANGE_ICON" -> {
                HomeData home = getHomeById(player.getUniqueId(), homeId);
                if (home == null) return;
                ItemStack cursor = event.getCursor();
                if (cursor != null && cursor.getType() != Material.AIR && cursor.getType().isItem()) {
                    home.icon = cursor.getType();
                    saveAll();
                    player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1.4f);
                    player.sendMessage(Component.text("Updated home icon to " + cursor.getType().name() + "!", NamedTextColor.GREEN));
                    openEditGUI(player, home);
                } else {
                    openIconPickerGUI(player, home, 0);
                }
            }
            case "PICK_ICON" -> {
                HomeData home = getHomeById(player.getUniqueId(), homeId);
                if (home == null) return;
                home.icon = clicked.getType();
                saveAll();
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1.4f);
                player.sendMessage(Component.text("Updated home icon to " + clicked.getType().name() + "!", NamedTextColor.GREEN));
                openEditGUI(player, home);
            }
            case "DELETE_HOME" -> {
                if (homeId != null && getHomes(player.getUniqueId()).removeIf(h -> h.id.equals(homeId))) {
                    saveAll();
                    player.playSound(player.getLocation(), Sound.ENTITY_ITEM_BREAK, 1f, 1.0f);
                    player.sendMessage(Component.text("Home deleted.", NamedTextColor.RED));
                }
                openMainGUI(player);
            }
            case "BACK_MAIN" -> openMainGUI(player);
            case "OPEN_EDIT" -> {
                HomeData home = getHomeById(player.getUniqueId(), homeId);
                if (home != null) openEditGUI(player, home);
            }
            default -> {
                if (action.startsWith("ICON_PAGE_") && homeId != null) {
                    int page = Integer.parseInt(action.substring("ICON_PAGE_".length()));
                    HomeData home = getHomeById(player.getUniqueId(), homeId);
                    if (home != null) openIconPickerGUI(player, home, page);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChatRename(AsyncChatEvent event) {
        Player player = event.getPlayer();
        UUID homeId = awaitingRename.remove(player.getUniqueId());
        if (homeId == null) return;

        event.setCancelled(true);
        String input = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();

        Bukkit.getScheduler().runTask(this, () -> {
            HomeData home = getHomeById(player.getUniqueId(), homeId);
            if (home == null) return;
            if (input.equalsIgnoreCase("cancel")) {
                player.sendMessage(Component.text("Rename cancelled.", NamedTextColor.GRAY));
                openEditGUI(player, home);
                return;
            }
            home.name = input.length() > 32 ? input.substring(0, 32) : input;
            saveAll();
            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.5f);
            player.sendMessage(Component.text("Home renamed to: " + home.name, NamedTextColor.GREEN));
            openEditGUI(player, home);
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        awaitingRename.remove(event.getPlayer().getUniqueId());
    }

    private void teleportPlayer(Player player, HomeData home) {
        player.closeInventory();
        World world = Bukkit.getWorld(home.worldName);
        if (world == null) {
            player.sendMessage(Component.text("That home's world is not loaded!", NamedTextColor.RED));
            return;
        }
        Location loc = new Location(world, home.x, home.y, home.z, home.yaw, home.pitch);
        player.teleportAsync(loc).thenAccept(success -> {
            if (success) {
                player.playSound(loc, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1f);
                player.sendMessage(Component.text("Teleported to " + home.name + "!", NamedTextColor.GREEN));
            }
        });
    }

    private List<HomeData> getHomes(UUID uuid) {
        return playerHomes.computeIfAbsent(uuid, k -> new ArrayList<>());
    }

    private HomeData getHomeById(UUID playerUuid, UUID homeId) {
        if (homeId == null) return null;
        for (HomeData home : getHomes(playerUuid)) {
            if (home.id.equals(homeId)) return home;
        }
        return null;
    }

    private void loadAll() {
        playerHomes.clear();
        if (!file.exists()) {
            getDataFolder().mkdirs();
            try { file.createNewFile(); } catch (IOException ignored) {}
        }
        config = YamlConfiguration.loadConfiguration(file);
        for (String uuidKey : config.getKeys(false)) {
            try {
                UUID playerUuid = UUID.fromString(uuidKey);
                ConfigurationSection ps = config.getConfigurationSection(uuidKey);
                if (ps == null) continue;
                List<HomeData> list = new ArrayList<>();
                for (String homeKey : ps.getKeys(false)) {
                    ConfigurationSection hs = ps.getConfigurationSection(homeKey);
                    if (hs == null) continue;
                    list.add(new HomeData(
                            UUID.fromString(homeKey),
                            hs.getString("name", "Home"),
                            Material.matchMaterial(hs.getString("icon", "RED_BED")),
                            hs.getString("world", "world"),
                            hs.getDouble("x"), hs.getDouble("y"), hs.getDouble("z"),
                            (float) hs.getDouble("yaw"), (float) hs.getDouble("pitch")
                    ));
                }
                playerHomes.put(playerUuid, list);
            } catch (Exception ignored) {}
        }
    }

    private void saveAll() {
        config = new YamlConfiguration();
        for (Map.Entry<UUID, List<HomeData>> entry : playerHomes.entrySet()) {
            String uuidKey = entry.getKey().toString();
            for (HomeData h : entry.getValue()) {
                String path = uuidKey + "." + h.id;
                config.set(path + ".name", h.name);
                config.set(path + ".icon", h.icon.name());
                config.set(path + ".world", h.worldName);
                config.set(path + ".x", h.x);
                config.set(path + ".y", h.y);
                config.set(path + ".z", h.z);
                config.set(path + ".yaw", h.yaw);
                config.set(path + ".pitch", h.pitch);
            }
        }
        try { config.save(file); } catch (IOException e) { getLogger().severe("Failed to save homes.yml: " + e.getMessage()); }
    }

    private ItemStack createItem(Material material, String name, List<Component> lore, String action, String homeId) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text(name, NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
            if (!lore.isEmpty()) {
                List<Component> clean = new ArrayList<>();
                for (Component c : lore) clean.add(c.decoration(TextDecoration.ITALIC, false));
                meta.lore(clean);
            }
            if (action != null) meta.getPersistentDataContainer().set(actionKey, PersistentDataType.STRING, action);
            if (homeId != null) meta.getPersistentDataContainer().set(homeIdKey, PersistentDataType.STRING, homeId);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private String formatMaterialName(Material mat) {
        String[] parts = mat.name().toLowerCase().split("_");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (!p.isEmpty()) sb.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1)).append(" ");
        }
        return sb.toString().trim();
    }

    private static class HomeData {
        final UUID id;
        String name;
        Material icon;
        final String worldName;
        final double x, y, z;
        final float yaw, pitch;

        HomeData(UUID id, String name, Material icon, Location loc) {
            this(id, name, icon, loc.getWorld().getName(), loc.getX(), loc.getY(), loc.getZ(), loc.getYaw(), loc.getPitch());
        }

        HomeData(UUID id, String name, Material icon, String worldName, double x, double y, double z, float yaw, float pitch) {
            this.id = id;
            this.name = name;
            this.icon = (icon != null && icon.isItem() && !icon.isAir()) ? icon : Material.RED_BED;
            this.worldName = worldName;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.pitch = pitch;
        }
    }
}
