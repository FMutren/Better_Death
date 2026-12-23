package top.fmutren.betterdeath.listener;

import org.bukkit.GameMode;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import top.fmutren.betterdeath.BetterDeathPlugin;
import top.fmutren.betterdeath.TextUtil;
import top.fmutren.betterdeath.service.HealthService;

/**
 * 主手右键使用 increase_heart_item 中配置的物品：立即消耗 1 个并增加剩余额外生命。
 * 使用道具只提高当前最大生命，不会修改死亡计数（即使死亡计数大于 1 也不会 -1）。
 */
public final class ItemUseListener implements Listener {

    private final BetterDeathPlugin plugin;

    public ItemUseListener(BetterDeathPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerInteract(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        // 右键可交互方块（箱子、门等）时原版不会使用手中的物品，此时不拦截方块交互。
        if (event.useItemInHand() == Event.Result.DENY) {
            return;
        }

        ItemStack item = event.getItem();
        Integer bonus = plugin.config().heartItemBonus(item);
        if (bonus == null) {
            return;
        }
        if (event.getPlayer().getGameMode() == GameMode.SPECTATOR) {
            return;
        }

        // 取消本次交互以阻止原版放置/食用。注意：CraftEngine 或其他插件的监听器
        // 可能已在更高/相同优先级的更早注册位置执行，无法撤销它们已经触发的效果；
        // 因此生命物品应使用没有其他右键行为的专用物品。
        event.setCancelled(true);
        event.setUseItemInHand(Event.Result.DENY);
        event.setUseInteractedBlock(Event.Result.DENY);

        HealthService.AddResult result = plugin.healthService().addExtraHealth(event.getPlayer(), bonus);
        if (result.atLimit()) {
            sendMessage(event, plugin.config().heartItemAtLimitMessage(), result);
            return;
        }

        consumeMainHand(event.getPlayer());
        sendMessage(event, plugin.config().heartItemUsedMessage(), result);
    }

    private void consumeMainHand(org.bukkit.entity.Player player) {
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand == null || hand.getType().isAir() || hand.getAmount() <= 0) {
            return;
        }
        int next = hand.getAmount() - 1;
        if (next <= 0) {
            player.getInventory().setItemInMainHand(null);
        } else {
            hand.setAmount(next);
            player.getInventory().setItemInMainHand(hand);
        }
    }

    private void sendMessage(PlayerInteractEvent event, String template, HealthService.AddResult result) {
        if (template == null || template.isEmpty()) {
            return;
        }
        String message = template
                .replace("%amount%", TextUtil.number(result.gained()))
                .replace("%max_health%", TextUtil.number(result.maxHealth()))
                .replace("%extra_health%", TextUtil.number(result.extraHealth()))
                .replace("%extra_limit%", TextUtil.number(result.extraLimit()));
        if (!message.isEmpty()) {
            event.getPlayer().sendMessage(message);
        }
    }
}
