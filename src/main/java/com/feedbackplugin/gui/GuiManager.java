package com.feedbackplugin.gui;

import com.feedbackplugin.FeedbackPlugin;
import com.feedbackplugin.config.PluginConfig;
import com.feedbackplugin.data.FeedbackEntry;
import com.feedbackplugin.data.FeedbackStorage;
import com.feedbackplugin.util.MessageUtil;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.NamespacedKey;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * GUI 管理器 —— 构建并驱动插件的全部图形界面。
 *
 * Folia 兼容要点：
 * 1. 所有打开/关闭 inventory 的操作都发生在玩家所属区域线程
 *    （由命令处理器通过 player.getScheduler() 调度，或由点击事件本身提供区域上下文）；
 * 2. 状态记录（待提交分类、聊天编辑项）使用 ConcurrentHashMap，跨区域线程安全；
 * 3. 使用 Bukkit.createInventory + InventoryHolder 实现，Paper/Folia 通用。
 */
public final class GuiManager {

    private static final int INV_SIZE = 54;
    private static final int PAGE_SIZE = 45;

    private final FeedbackPlugin plugin;
    private final PluginConfig config;
    private final FeedbackStorage storage;

    /** 玩家点击预设分类后记录的待提交分类，提交书本反馈时使用 */
    private final Map<UUID, String> pendingCategory = new ConcurrentHashMap<>();
    /** 玩家正在通过聊天编辑的配置项路径 */
    private final Map<UUID, String> editingConfig = new ConcurrentHashMap<>();
    /** 用于标记本插件发放的反馈书本（PersistentDataContainer 键） */
    public static final NamespacedKey BOOK_KEY =
            new NamespacedKey("feedbackplugin", "feedback_book");
    public static final NamespacedKey CATEGORY_KEY =
            new NamespacedKey("feedbackplugin", "feedback_category");
    public static final PersistentDataType<String, String> STRING_TYPE = PersistentDataType.STRING;

    public GuiManager(FeedbackPlugin plugin, PluginConfig config, FeedbackStorage storage) {
        this.plugin = plugin;
        this.config = config;
        this.storage = storage;
    }

    // ==================== 通用工具 ====================

    private ItemStack item(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            if (lore.length > 0) {
                meta.setLore(Arrays.asList(lore));
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private void fillBorder(Inventory inv) {
        ItemStack filler = item(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < INV_SIZE; i++) {
            if (inv.getItem(i) == null) {
                inv.setItem(i, filler);
            }
        }
    }

    private Inventory create(MenuHolder holder, String title) {
        Inventory inv = Bukkit.createInventory(holder, INV_SIZE, title);
        holder.setInventory(inv);
        return inv;
    }

    public void setPendingCategory(UUID uuid, String category) {
        pendingCategory.put(uuid, category);
    }

    public String consumePendingCategory(UUID uuid) {
        return pendingCategory.remove(uuid);
    }

    /** 判断玩家是否领取过本插件的反馈书本 */
    public boolean hasPendingCategory(UUID uuid) {
        return pendingCategory.containsKey(uuid);
    }

    public Map<UUID, String> getEditingConfig() {
        return editingConfig;
    }

    /** 玩家退出时清理其临时状态，避免内存泄漏 */
    public void cleanupPlayer(UUID uuid) {
        pendingCategory.remove(uuid);
        editingConfig.remove(uuid);
    }

    /**
     * 从玩家背包移除本插件发放的反馈书本。
     * 通过 PersistentDataContainer 中的持有人 UUID 识别，避免误删玩家自己的书。
     * 返回是否至少移除了一本。
     */
    public boolean removeFeedbackBooks(Player player) {
        boolean removed = false;
        org.bukkit.inventory.PlayerInventory inv = player.getInventory();
        String uuid = player.getUniqueId().toString();
        // 先处理主手、副手与盔甲槽（它们不在 getStorageContents 的下标范围内）
        if (isFeedbackBook(inv.getItemInMainHand(), uuid)) {
            inv.setItemInMainHand(null);
            removed = true;
        }
        if (isFeedbackBook(inv.getItemInOffHand(), uuid)) {
            inv.setItemInOffHand(null);
            removed = true;
        }
        ItemStack[] armor = inv.getArmorContents();
        for (int i = 0; i < armor.length; i++) {
            if (isFeedbackBook(armor[i], uuid)) {
                armor[i] = null;
                removed = true;
            }
        }
        inv.setArmorContents(armor);
        // 再处理背包主储物区（含快捷栏）
        ItemStack[] contents = inv.getStorageContents();
        for (int i = 0; i < contents.length; i++) {
            if (isFeedbackBook(contents[i], uuid)) {
                contents[i] = null;
                removed = true;
            }
        }
        inv.setStorageContents(contents);
        return removed;
    }

    /** 判断某个物品是否为本插件发放给指定玩家的反馈书本。 */
    private boolean isFeedbackBook(ItemStack stack, String ownerUuid) {
        if (stack == null) return false;
        Material type = stack.getType();
        if (type != Material.WRITABLE_BOOK && type != Material.WRITTEN_BOOK) return false;
        ItemMeta meta = stack.getItemMeta();
        if (!(meta instanceof BookMeta)) return false;
        return ownerUuid.equals(meta.getPersistentDataContainer().get(BOOK_KEY, STRING_TYPE));
    }

    // ==================== 玩家菜单 ====================

    /** 打开玩家反馈主菜单 */
    public void openPlayerMenu(Player player) {
        MenuHolder holder = new MenuHolder("player-menu", 0, 0);
        Inventory inv = create(holder, config.getTitle("player-menu"));
        int slot = 10;
        for (Map<String, Object> cat : config.getPresetCategories()) {
            if (!Boolean.TRUE.equals(cat.get("enabled"))) {
                continue;
            }
            Material mat = (Material) cat.getOrDefault("material", Material.BOOK);
            String name = (String) cat.get("name");
            String desc = (String) cat.get("description");
            inv.setItem(slot++, item(mat, "§e" + name,
                    "§7" + desc,
                    "",
                    "§a左键点击 §7→ 选择此分类并用书本填写内容"));
        }
        if (config.isAllowCustomInput()) {
            inv.setItem(49, item(Material.WRITABLE_BOOK, config.getButton("custom"),
                    "§7打开书本界面自由输入反馈内容"));
        }
        inv.setItem(50, item(Material.BOOKSHELF, config.getButton("my-feedback"),
                "§7查看你已提交的反馈记录"));
        inv.setItem(53, item(Material.BARRIER, config.getButton("close")));
        fillBorder(inv);
        player.openInventory(inv);
    }

    /** 发放反馈专用书本，玩家书写并签封后自动提交 */
    public void giveFeedbackBook(Player player, String category) {
        // 统一冷却检查：无论在预设分类还是自由输入入口，都在此拦截
        int left = plugin.getCooldownRemaining(player.getUniqueId());
        if (left > 0) {
            MessageUtil.send(player, config.msg("cooldown", "{seconds}", String.valueOf(left)));
            return;
        }
        pendingCategory.put(player.getUniqueId(), category);
        ItemStack book = new ItemStack(Material.WRITABLE_BOOK);
        BookMeta meta = (BookMeta) book.getItemMeta();
        if (meta != null) {
            meta.setTitle("反馈插件");
            meta.setAuthor(player.getName());
            // 用 PersistentDataContainer 给书本绑定身份与分类，签封时据此识别，
            // 避免玩家签封其他书本时误提交反馈
            PersistentDataContainer pdc = meta.getPersistentDataContainer();
            pdc.set(BOOK_KEY, STRING_TYPE, player.getUniqueId().toString());
            pdc.set(CATEGORY_KEY, STRING_TYPE, category);
            // 书页保持空白：说明文字通过聊天发送，避免被误当作反馈内容提交
            book.setItemMeta(meta);
        }
        if (player.getInventory().getItemInMainHand().getType() == Material.AIR) {
            player.getInventory().setItemInMainHand(book);
        } else {
            Map<Integer, ItemStack> leftover = player.getInventory().addItem(book);
            if (!leftover.isEmpty()) {
                MessageUtil.send(player, "§c你的背包已满，无法获得反馈书本！");
                pendingCategory.remove(player.getUniqueId());
                return;
            }
        }
        player.closeInventory();
        MessageUtil.send(player, "§a已获得反馈书本，请§e手持并右键§a打开书写，写完后点击§e签封§a按钮即可提交，分类：§b" + category);
    }

    /** 打开玩家的反馈记录列表 */
    public void openMyFeedback(Player player, int page) {
        List<FeedbackEntry> list = storage.getByPlayer(player.getUniqueId());
        int totalPages = Math.max(1, (list.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        page = Math.max(0, Math.min(page, totalPages - 1));
        MenuHolder holder = new MenuHolder("my-feedback", page, 0);
        Inventory inv = create(holder, config.getTitle("player-menu") + " §8- 我的反馈");
        int start = page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE && start + i < list.size(); i++) {
            FeedbackEntry e = list.get(start + i);
            String status = e.isRead() ? "§a已读" : "§e未读";
            inv.setItem(i, item(Material.PAPER, "§b#" + e.getId() + " §7" + e.getCategory(),
                    "§7内容：§f" + shorten(e.getContent(), 40),
                    "§7时间：§f" + storage.formatTime(e.getTimestamp()),
                    "§7状态：" + status));
        }
        inv.setItem(45, item(Material.BOOK, config.getButton("my-feedback")));
        inv.setItem(49, item(Material.BARRIER, config.getButton("back")));
        if (page > 0) {
            inv.setItem(48, item(Material.ARROW, config.getButton("previous-page")));
        }
        if (page < totalPages - 1) {
            inv.setItem(50, item(Material.ARROW, config.getButton("next-page")));
        }
        fillBorder(inv);
        player.openInventory(inv);
    }

    private String shorten(String text, int max) {
        String t = MessageUtil.stripColor(text).replace("\n", " ");
        return t.length() <= max ? t : t.substring(0, max) + "...";
    }

    // ==================== 管理菜单 ====================

    /** 打开管理员反馈列表 */
    public void openAdminList(Player player, int page) {
        List<FeedbackEntry> list = storage.getAll();
        int totalPages = Math.max(1, (list.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        page = Math.max(0, Math.min(page, totalPages - 1));
        MenuHolder holder = new MenuHolder("admin-list", page, 0);
        Inventory inv = create(holder, config.getTitle("admin-list"));
        int start = page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE && start + i < list.size(); i++) {
            FeedbackEntry e = list.get(start + i);
            String status = e.isRead() ? "§a已读" : "§e未读";
            inv.setItem(i, item(e.isRead() ? Material.MAP : Material.FILLED_MAP,
                    "§6#" + e.getId() + " §7" + e.getPlayerName() + " §8- " + e.getCategory(),
                    "§7内容：§f" + shorten(e.getContent(), 40),
                    "§7时间：§f" + storage.formatTime(e.getTimestamp()),
                    "§7状态：" + status,
                    "",
                    "§a点击 §7查看详情并管理"));
        }
        inv.setItem(45, item(Material.COMPASS, config.getButton("list"), "§7共 " + list.size() + " 条，未读 " + storage.unreadCount() + " 条"));
        inv.setItem(46, item(Material.BOOKSHELF, config.getButton("stats")));
        inv.setItem(47, item(Material.COMPARATOR, config.getButton("config")));
        inv.setItem(49, item(Material.BARRIER, config.getButton("close")));
        if (page > 0) {
            inv.setItem(48, item(Material.ARROW, config.getButton("previous-page")));
        }
        if (page < totalPages - 1) {
            inv.setItem(50, item(Material.ARROW, config.getButton("next-page")));
        }
        fillBorder(inv);
        player.openInventory(inv);
    }

    /** 打开单条反馈详情（管理员） */
    public void openAdminDetail(Player player, int id, int backPage) {
        FeedbackEntry entry = storage.get(id);
        if (entry == null) {
            MessageUtil.send(player, config.msg("invalid-id"));
            return;
        }
        MenuHolder holder = new MenuHolder("admin-detail", backPage, id);
        Inventory inv = create(holder, config.getTitle("admin-detail") + " §8#" + id);
        List<String> lore = new ArrayList<>();
        lore.add("§7编号：§f#" + entry.getId());
        lore.add("§7提交者：§f" + entry.getPlayerName());
        lore.add("§7UUID：§8" + entry.getPlayerUuid());
        lore.add("§7分类：§f" + entry.getCategory());
        lore.add("§7时间：§f" + storage.formatTime(entry.getTimestamp()));
        lore.add("§7状态：" + (entry.isRead() ? "§a已读" : "§e未读"));
        lore.add("");
        lore.add("§7内容：");
        for (String line : entry.getContent().split("\n")) {
            lore.add("§f" + shorten(line, 60));
        }
        inv.setItem(22, item(Material.BOOK, "§b§l反馈内容", lore.toArray(new String[0])));
        inv.setItem(30, item(Material.GREEN_CONCRETE, config.getButton("mark-read"),
                "§7将此反馈标记为已读"));
        inv.setItem(32, item(Material.RED_CONCRETE, config.getButton("delete"),
                "§c§l警告：§7此操作不可撤销"));
        inv.setItem(40, item(Material.BARRIER, config.getButton("back")));
        fillBorder(inv);
        player.openInventory(inv);
    }

    /** 打开配置中心：左键增加/切换，右键减少/切换 */
    public void openAdminConfig(Player player) {
        MenuHolder holder = new MenuHolder("admin-config", 0, 0);
        Inventory inv = create(holder, config.getTitle("admin-config"));

        inv.setItem(10, toggleItem("debug", "§b调试日志", Material.REDSTONE_LAMP));
        inv.setItem(11, numberItem("cooldown-seconds", "§b冷却时间（秒）", Material.CLOCK, 5, 0));
        inv.setItem(12, numberItem("max-content-length", "§b内容长度上限", Material.PAPER, 50, 1));
        inv.setItem(13, toggleItem("allow-custom-input", "§b允许自由输入", Material.WRITABLE_BOOK));
        inv.setItem(14, toggleItem("notify-admin-on-submit", "§b通知管理员", Material.BELL));
        inv.setItem(15, toggleItem("notify-player-on-submit", "§b通知提交者", Material.ENDER_EYE));
        inv.setItem(16, numberItem("max-feedbacks", "§b最大保留条数", Material.CHEST, 100, 0));
        inv.setItem(18, item(Material.ANVIL, "§b§l消息前缀",
                "§7当前：§f" + MessageUtil.stripColor(config.getPrefix()),
                "",
                "§a点击 §7后在聊天栏输入新前缀"));
        inv.setItem(19, item(Material.OAK_SIGN, "§b§l玩家菜单标题",
                "§7当前：§f" + MessageUtil.stripColor(config.getTitle("player-menu")),
                "",
                "§a点击 §7后在聊天栏输入新标题"));
        inv.setItem(20, item(Material.OAK_SIGN, "§b§l管理列表标题",
                "§7当前：§f" + MessageUtil.stripColor(config.getTitle("admin-list")),
                "",
                "§a点击 §7后在聊天栏输入新标题"));
        inv.setItem(21, item(Material.OAK_SIGN, "§b§l配置中心标题",
                "§7当前：§f" + MessageUtil.stripColor(config.getTitle("admin-config")),
                "",
                "§a点击 §7后在聊天栏输入新标题"));
        inv.setItem(22, item(Material.COMPARATOR, "§e§l重载配置",
                "§7重新加载 config.yml 与 messages.yml"));
        inv.setItem(23, item(Material.FIREWORK_ROCKET, "§a§l保存配置",
                "§7将当前设置写入磁盘"));

        List<Map<String, Object>> cats = config.getPresetCategories();
        int slot = 30;
        for (int i = 0; i < cats.size() && slot < 37; i++) {
            Map<String, Object> cat = cats.get(i);
            boolean enabled = Boolean.TRUE.equals(cat.get("enabled"));
            Material mat = (Material) cat.getOrDefault("material", Material.BOOK);
            inv.setItem(slot++, item(mat, (enabled ? "§a✔ " : "§c✘ ") + cat.get("name"),
                    "§7" + cat.get("description"),
                    "",
                    "§a点击 §7切换启用/禁用"));
        }
        inv.setItem(49, item(Material.BARRIER, config.getButton("back")));
        fillBorder(inv);
        player.openInventory(inv);
    }

    private ItemStack toggleItem(String path, String display, Material mat) {
        boolean value = config.getConfig().getBoolean(path, false);
        return item(mat, display,
                "§7状态：" + (value ? "§a已开启" : "§c已关闭"),
                "§a点击 §7切换");
    }

    private ItemStack numberItem(String path, String display, Material mat, int step, int min) {
        int value = config.getConfig().getInt(path, min);
        return item(mat, display,
                "§7当前值：§f" + value,
                "",
                "§a左键 §7+" + step + "　§c右键 §7-" + step);
    }

    /** 打开统计界面 */
    public void openAdminStats(Player player) {
        MenuHolder holder = new MenuHolder("admin-stats", 0, 0);
        Inventory inv = create(holder, config.getTitle("admin-stats"));
        Map<String, Integer> byCategory = new LinkedHashMap<>();
        for (FeedbackEntry e : storage.getAll()) {
            byCategory.merge(e.getCategory(), 1, Integer::sum);
        }
        inv.setItem(20, item(Material.CHEST, "§b§l反馈总数", "§f" + storage.size() + " 条"));
        inv.setItem(22, item(Material.FILLED_MAP, "§e§l未读反馈", "§f" + storage.unreadCount() + " 条"));
        inv.setItem(24, item(Material.BOOKSHELF, "§a§l分类统计"));
        int slot = 30;
        for (Map.Entry<String, Integer> e : byCategory.entrySet()) {
            if (slot >= 39) break;
            inv.setItem(slot++, item(Material.PAPER, "§7" + e.getKey(), "§f" + e.getValue() + " 条"));
        }
        inv.setItem(49, item(Material.BARRIER, config.getButton("back")));
        fillBorder(inv);
        player.openInventory(inv);
    }

    // ==================== 点击处理 ====================

    /** 由 GuiListener 在玩家区域线程中调用 */
    public void handleClick(Player player, MenuHolder holder, int slot, ClickType click) {
        if (!player.hasPermission("feedback.admin") && !holder.type.startsWith("player")
                && !holder.type.equals("my-feedback")) {
            return;
        }
        switch (holder.type) {
            case "player-menu" -> handlePlayerMenu(player, slot);
            case "my-feedback" -> handleMyFeedback(player, holder, slot);
            case "admin-list" -> handleAdminList(player, holder, slot);
            case "admin-detail" -> handleAdminDetail(player, holder, slot);
            case "admin-config" -> handleAdminConfig(player, slot, click);
            case "admin-stats" -> {
                if (slot == 49) openAdminList(player, 0);
            }
            default -> { }
        }
    }

    private void handlePlayerMenu(Player player, int slot) {
        if (slot == 49) {
            if (!config.isAllowCustomInput()) {
                MessageUtil.send(player, "§c自由输入反馈已被管理员关闭，请选择预设分类。");
                return;
            }
            giveFeedbackBook(player, "自定义输入");
            return;
        }
        if (slot == 50) {
            openMyFeedback(player, 0);
            return;
        }
        if (slot == 53) {
            player.closeInventory();
            return;
        }
        int idx = 0;
        for (Map<String, Object> cat : config.getPresetCategories()) {
            if (!Boolean.TRUE.equals(cat.get("enabled"))) continue;
            if (slot == 10 + idx) {
                if (plugin.getCooldownRemaining(player.getUniqueId()) > 0) {
                    MessageUtil.send(player, config.msg("cooldown",
                            "{seconds}", String.valueOf(plugin.getCooldownRemaining(player.getUniqueId()))));
                    return;
                }
                giveFeedbackBook(player, (String) cat.get("name"));
                return;
            }
            idx++;
        }
    }

    private void handleMyFeedback(Player player, MenuHolder holder, int slot) {
        if (slot == 49) {
            openPlayerMenu(player);
        } else if (slot == 48 && holder.page > 0) {
            openMyFeedback(player, holder.page - 1);
        } else if (slot == 50) {
            openMyFeedback(player, holder.page + 1);
        }
    }

    private void handleAdminList(Player player, MenuHolder holder, int slot) {
        if (slot == 45) return;
        if (slot == 46) {
            openAdminStats(player);
        } else if (slot == 47) {
            openAdminConfig(player);
        } else if (slot == 49) {
            player.closeInventory();
        } else if (slot == 48 && holder.page > 0) {
            openAdminList(player, holder.page - 1);
        } else if (slot == 50) {
            openAdminList(player, holder.page + 1);
        } else if (slot < PAGE_SIZE) {
            List<FeedbackEntry> list = storage.getAll();
            int index = holder.page * PAGE_SIZE + slot;
            if (index < list.size()) {
                openAdminDetail(player, list.get(index).getId(), holder.page);
            }
        }
    }

    private void handleAdminDetail(Player player, MenuHolder holder, int slot) {
        if (slot == 40) {
            openAdminList(player, holder.page);
        } else if (slot == 30) {
            if (storage.markRead(holder.data)) {
                MessageUtil.send(player, config.msg("feedback-marked-read", "{id}", String.valueOf(holder.data)));
                openAdminDetail(player, holder.data, holder.page);
            }
        } else if (slot == 32) {
            if (storage.delete(holder.data)) {
                MessageUtil.send(player, config.msg("feedback-deleted", "{id}", String.valueOf(holder.data)));
                openAdminList(player, holder.page);
            }
        }
    }

    private void handleAdminConfig(Player player, int slot, ClickType click) {
        boolean right = click == ClickType.RIGHT;
        switch (slot) {
            case 10 -> config.setConfigValue("debug", !config.getConfig().getBoolean("debug", false));
            case 11 -> adjustNumber("cooldown-seconds", 5, 0, right);
            case 12 -> adjustNumber("max-content-length", 50, 1, right);
            case 13 -> config.setConfigValue("allow-custom-input", !config.getConfig().getBoolean("allow-custom-input", true));
            case 14 -> config.setConfigValue("notify-admin-on-submit", !config.getConfig().getBoolean("notify-admin-on-submit", true));
            case 15 -> config.setConfigValue("notify-player-on-submit", !config.getConfig().getBoolean("notify-player-on-submit", true));
            case 16 -> adjustNumber("max-feedbacks", 100, 0, right);
            case 18 -> {
                editingConfig.put(player.getUniqueId(), "prefix");
                player.closeInventory();
                MessageUtil.send(player, "§a请在聊天栏输入新的消息前缀（输入后自动生效）：");
                return;
            }
            case 19 -> {
                editingConfig.put(player.getUniqueId(), "gui-titles.player-menu");
                player.closeInventory();
                MessageUtil.send(player, "§a请在聊天栏输入新的玩家菜单标题（支持 § 颜色代码）：");
                return;
            }
            case 20 -> {
                editingConfig.put(player.getUniqueId(), "gui-titles.admin-list");
                player.closeInventory();
                MessageUtil.send(player, "§a请在聊天栏输入新的管理列表标题（支持 § 颜色代码）：");
                return;
            }
            case 21 -> {
                editingConfig.put(player.getUniqueId(), "gui-titles.admin-config");
                player.closeInventory();
                MessageUtil.send(player, "§a请在聊天栏输入新的配置中心标题（支持 § 颜色代码）：");
                return;
            }
            case 22 -> {
                config.reload();
                MessageUtil.send(player, config.msg("config-reloaded"));
                return;
            }
            case 23 -> {
                config.saveConfig();
                config.saveMessages();
                MessageUtil.send(player, config.msg("config-saved"));
                return;
            }
            case 49 -> {
                openAdminList(player, 0);
                return;
            }
            default -> {
                if (slot >= 30 && slot < 37) {
                    int idx = slot - 30;
                    List<Map<String, Object>> cats = config.getPresetCategories();
                    if (idx < cats.size()) {
                        boolean enabled = Boolean.TRUE.equals(cats.get(idx).get("enabled"));
                        cats.get(idx).put("enabled", !enabled);
                        config.setConfigValue("preset-categories", cats);
                    }
                }
            }
        }
        openAdminConfig(player);
    }

    private void adjustNumber(String path, int step, int min, boolean decrease) {
        int cur = config.getConfig().getInt(path, min);
        int next = decrease ? cur - step : cur + step;
        config.setConfigValue(path, Math.max(min, next));
    }

    /** 处理聊天栏编辑配置项（已在玩家区域线程中调用，path 由监听器原子取出） */
    public void handleChatInput(Player player, String path, String input) {
        if (path == null) return;
        config.setConfigValue(path, input);
        MessageUtil.send(player, config.msg("config-saved"));
        openAdminConfig(player);
    }

    // ==================== InventoryHolder ====================

    public static final class MenuHolder implements InventoryHolder {
        private final String type;
        private final int page;
        private final int data;
        private Inventory inventory;

        public MenuHolder(String type, int page, int data) {
            this.type = type;
            this.page = page;
            this.data = data;
        }

        public String getType() {
            return type;
        }

        public int getPage() {
            return page;
        }

        public int getData() {
            return data;
        }

        public void setInventory(Inventory inventory) {
            this.inventory = inventory;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
