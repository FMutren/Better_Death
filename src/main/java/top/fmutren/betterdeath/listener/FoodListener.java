package top.fmutren.betterdeath.listener;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import top.fmutren.betterdeath.BetterDeathPlugin;
import top.fmutren.betterdeath.service.HealthService;

/**
 * 每 tick 检查玩家的饱食度（饱和度，{@link Player#getSaturation()}）：
 * 达到 20 且死亡计数大于 0 时：死亡计数 -1，清空饱食度（饱和度）与消耗度，并发送配置的提示。
 * 不修改饥饿值（{@link Player#getFoodLevel()}，食物条）。
 * 直接按饱食度值判断，不依赖饥饿值从不足 20 提升到 20 的事件。
 */
public final class FoodListener implements Runnable {

    private static final float FULL_SATURATION = 20.0F;

    private final BetterDeathPlugin plugin;

    public FoodListener(BetterDeathPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getSaturation() < FULL_SATURATION) {
                continue;
            }
            HealthService health = plugin.healthService();
            if (health.deaths(player) <= 0.0) {
                continue;
            }

            health.decrementDeaths(player);

            // 只清空饱食度（饱和度）与消耗度，不修改饥饿值（食物条）。
            player.setSaturation(0.0F);
            player.setExhaustion(0.0F);

            String message = plugin.config().foodMessage();
            if (message != null && !message.isEmpty()) {
                player.sendMessage(message);
            }
        }
    }
}
