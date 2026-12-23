package top.fmutren.betterdeath.listener;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import top.fmutren.betterdeath.BetterDeathPlugin;
import top.fmutren.betterdeath.service.HealthService;

/**
 * 饱食度达到 20 时：死亡计数 -1，清空饱食度/饱和度/消耗度，并发送配置的提示。
 * 死亡计数为 0 时不触发，避免无意义地清空饱食度。
 */
public final class FoodListener implements Listener {

    private static final int MAX_FOOD_LEVEL = 20;

    private final BetterDeathPlugin plugin;

    public FoodListener(BetterDeathPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFoodLevelChange(FoodLevelChangeEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        // 只在饱食度从不足 20 提升到 20 时触发，避免已满时继续吃可一直食用的物品重复触发。
        if (player.getFoodLevel() >= MAX_FOOD_LEVEL || event.getFoodLevel() < MAX_FOOD_LEVEL) {
            return;
        }
        HealthService health = plugin.healthService();
        if (health.deaths(player) <= 0) {
            return;
        }

        health.decrementDeaths(player);

        // 把本次事件的结果改为 0，并清空饱和度与消耗度，避免残留饱食效果。
        event.setFoodLevel(0);
        player.setSaturation(0.0F);
        player.setExhaustion(0.0F);

        String message = plugin.config().foodMessage();
        if (message != null && !message.isEmpty()) {
            player.sendMessage(message);
        }
    }
}
