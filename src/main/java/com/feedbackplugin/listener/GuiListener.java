package com.feedbackplugin.listener;

import com.feedbackplugin.FeedbackPlugin;
import com.feedbackplugin.gui.GuiManager;
import com.feedbackplugin.util.MessageUtil;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/**
 * GUI 点击监听器 —— 屏蔽所有自定义菜单的误操作，并将点击事件派发给 GuiManager 处理。
 * Folia 下 InventoryClickEvent 运行在该玩家所属区域线程，因此可直接操作玩家物品栏。
 */
public final class GuiListener implements Listener {

    private final FeedbackPlugin plugin;
    private final GuiManager guiManager;

    public GuiListener(FeedbackPlugin plugin) {
        this.plugin = plugin;
        this.guiManager = plugin.getGuiManager();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        InventoryHolder holder = event.getInventory().getHolder();
        if (!(holder instanceof GuiManager.MenuHolder menuHolder)) {
            return;
        }
        // 屏蔽自定义 GUI 内的一切取出、放置、拖拽、换位、快捷移动
        event.setCancelled(true);
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType().isAir()) {
            return;
        }
        // 阻止 Shift+点击 与数字键交换导致的物品丢失
        if (event.getClick() == ClickType.SHIFT_LEFT || event.getClick() == ClickType.SHIFT_RIGHT
                || event.getClick() == ClickType.NUMBER_KEY) {
            return;
        }
        guiManager.handleClick(player, menuHolder, event.getSlot(), event.getClick());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof GuiManager.MenuHolder) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getInventory().getHolder() instanceof GuiManager.MenuHolder) {
            // 关闭时无需额外清理：所有状态在点击时即时保存；此处预留钩子便于后续扩展。
        }
    }
}
