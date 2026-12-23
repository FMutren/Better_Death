package top.fmutren.betterdeath.listener;

import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import top.fmutren.betterdeath.BetterDeathPlugin;

/**
 * CraftEngine 默认使用 delay-configuration-load 异步加载物品；
 * 在初始加载完成或 /ce reload 后触发该事件，用于校验配置中的 CE 物品是否存在。
 */
public final class CraftEngineListener implements Listener {

    private final BetterDeathPlugin plugin;

    public CraftEngineListener(BetterDeathPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onCraftEngineReload(CraftEngineReloadEvent event) {
        plugin.onCraftEngineReload();
    }
}
