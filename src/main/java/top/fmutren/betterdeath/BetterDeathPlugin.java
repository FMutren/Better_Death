package top.fmutren.betterdeath;

import net.momirealms.craftengine.core.plugin.CraftEngine;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import top.fmutren.betterdeath.command.BetterDeathCommand;
import top.fmutren.betterdeath.config.PluginConfig;
import top.fmutren.betterdeath.core.HealthRules;
import top.fmutren.betterdeath.listener.CraftEngineListener;
import top.fmutren.betterdeath.listener.DeathListener;
import top.fmutren.betterdeath.listener.FoodListener;
import top.fmutren.betterdeath.listener.ItemUseListener;
import top.fmutren.betterdeath.service.HealthService;

public final class BetterDeathPlugin extends JavaPlugin {

    private PluginConfig config;
    private HealthService healthService;
    private BukkitTask foodTask;
    private volatile boolean craftEngineReloadSeen;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.config = PluginConfig.load(this);
        this.healthService = new HealthService(this, config);

        getServer().getPluginManager().registerEvents(new DeathListener(this), this);
        this.foodTask = getServer().getScheduler().runTaskTimer(this, new FoodListener(this), 1L, 1L);
        getServer().getPluginManager().registerEvents(new ItemUseListener(this), this);
        getServer().getPluginManager().registerEvents(new CraftEngineListener(this), this);

        PluginCommand command = getCommand("betterdeath");
        if (command != null) {
            BetterDeathCommand executor = new BetterDeathCommand(this);
            command.setExecutor(executor);
            command.setTabCompleter(executor);
        } else {
            getLogger().warning("未找到 betterdeath 命令，请检查 plugin.yml。");
        }

        for (Player player : Bukkit.getOnlinePlayers()) {
            healthService.apply(player);
        }

        // CraftEngine 默认延迟加载配置；只有在它已就绪时才立即校验生命物品，
        // 否则等待 CraftEngineReloadEvent（初始加载完成 / /ce reload）后再校验。
        boolean heartItemsValidated = refreshHeartItemsIfReady();

        HealthRules rules = config.rules();
        getLogger().info("Better_Death 已启用：初始生命按玩家无额外生命/无死亡扣除时的最大生命实时计算，"
                + "每次死亡扣除 " + TextUtil.number(rules.healthLossPercentage()) + "% 初始生命"
                + "，基础最低 " + TextUtil.number(rules.minHealth())
                + "，额外生命上限 " + TextUtil.number(rules.extraHealthLimit())
                + "（抵消一次死亡需 " + TextUtil.number(rules.extraLifeDeathCost()) + " 点）"
                + "，配置生命物品 " + config.configuredHeartItems().size() + " 种"
                + (heartItemsValidated
                ? "（已校验生效 " + config.increaseHeartItems().size() + " 种）。"
                : "（等待 CraftEngine 加载完成后校验）。"));
    }

    @Override
    public void onDisable() {
        if (foodTask != null) {
            foodTask.cancel();
            foodTask = null;
        }
        if (healthService != null) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                healthService.removeHealthModifier(player);
            }
        }
    }

    /**
     * 重载 config.yml，并按新配置刷新所有在线玩家的最大生命。
     */
    public void reloadPluginConfig() {
        reloadConfig();
        this.config = PluginConfig.load(this);
        if (healthService != null) {
            healthService.reload(config);
            for (Player player : Bukkit.getOnlinePlayers()) {
                healthService.apply(player);
            }
        }
        refreshHeartItemsIfReady();
    }

    /**
     * CraftEngine 完成初始加载或执行 /ce reload 后会触发该事件；
     * 此时重新校验 increase_heart_item，输出未找到的物品并跳过，同时接纳新增物品。
     */
    public void onCraftEngineReload() {
        craftEngineReloadSeen = true;
        if (config != null) {
            config.validateHeartItems();
        }
    }

    private boolean refreshHeartItemsIfReady() {
        if (config == null) {
            return false;
        }
        if (!craftEngineReloadSeen && !isCraftEngineReady()) {
            return false;
        }
        craftEngineReloadSeen = true;
        config.validateHeartItems();
        return true;
    }

    private boolean isCraftEngineReady() {
        try {
            CraftEngine engine = CraftEngine.instance();
            return engine != null && engine.isFullyLoaded();
        } catch (Throwable throwable) {
            return false;
        }
    }

    public PluginConfig config() {
        return config;
    }

    public HealthService healthService() {
        return healthService;
    }
}
