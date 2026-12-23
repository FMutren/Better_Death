package top.fmutren.betterdeath.service;

import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import top.fmutren.betterdeath.BetterDeathPlugin;
import top.fmutren.betterdeath.config.PluginConfig;
import top.fmutren.betterdeath.core.HealthRules;

import java.util.logging.Level;

/**
 * 管理玩家的死亡计数、剩余额外生命以及最大生命属性。
 *
 * 数据保存在玩家 PersistentDataContainer 中，随玩家存档持久化：
 * <ul>
 *     <li>deaths：死亡计数，支持小数（额外生命足够时完全抵消不增加；不足时增加不足比例；饱食度满 20 时 -1，最低 0）</li>
 *     <li>extra_health：剩余额外生命（使用道具增加，死亡抵消或部分抵消时消耗；不会自动恢复）</li>
 * </ul>
 *
 * “初始生命”不是固定值或配置值：每次计算时先移除本插件添加的临时属性修饰符，
 * 再读取玩家的 MAX_HEALTH 属性值。这样得到的就是玩家在没有额外生命、没有死亡扣除时
 * 的生命上限（其他插件提供的基础值/修饰符仍会保留）。本插件通过一个临时
 * MULTIPLY_SCALAR_1 修饰符把最终生命上限缩放到“基础生命 + 剩余额外生命”。
 */
public final class HealthService {

    private final BetterDeathPlugin plugin;
    private final NamespacedKey deathsKey;
    private final NamespacedKey extraHealthKey;
    private final NamespacedKey healthAdjustmentKey;
    private HealthRules rules;

    public HealthService(BetterDeathPlugin plugin, PluginConfig config) {
        this.plugin = plugin;
        this.deathsKey = new NamespacedKey(plugin, "deaths");
        this.extraHealthKey = new NamespacedKey(plugin, "extra_health");
        this.healthAdjustmentKey = new NamespacedKey(plugin, "health_adjustment");
        this.rules = config.rules();
    }

    public void reload(PluginConfig config) {
        this.rules = config.rules();
    }

    public HealthRules rules() {
        return rules;
    }

    /**
     * 读取死亡计数（支持小数）。
     * 旧版本存的是整数，读取到旧数据时会自动转换为小数保存。
     */
    public double deaths(Player player) {
        var pdc = player.getPersistentDataContainer();
        try {
            Double stored = pdc.get(deathsKey, PersistentDataType.DOUBLE);
            if (stored != null) {
                return sanitizeDeaths(stored);
            }
        } catch (RuntimeException ignored) {
            // 旧数据为 INTEGER 类型时，按 DOUBLE 读取可能失败，继续尝试旧类型。
        }
        try {
            Integer legacy = pdc.get(deathsKey, PersistentDataType.INTEGER);
            if (legacy != null) {
                double migrated = sanitizeDeaths(legacy);
                pdc.set(deathsKey, PersistentDataType.DOUBLE, migrated);
                return migrated;
            }
        } catch (RuntimeException ignored) {
            // 忽略类型不匹配，按 0 处理。
        }
        return 0.0;
    }

    private static double sanitizeDeaths(double value) {
        return Double.isFinite(value) ? Math.max(0.0, value) : 0.0;
    }

    public void setDeaths(Player player, double deaths) {
        double value = Double.isFinite(deaths) ? Math.max(0.0, deaths) : 0.0;
        player.getPersistentDataContainer().set(deathsKey, PersistentDataType.DOUBLE, value);
    }

    public double storedExtra(Player player) {
        Double stored = player.getPersistentDataContainer().get(extraHealthKey, PersistentDataType.DOUBLE);
        if (stored == null || !Double.isFinite(stored) || stored < 0.0) {
            return 0.0;
        }
        return stored;
    }

    public void setStoredExtra(Player player, double extra) {
        player.getPersistentDataContainer().set(extraHealthKey, PersistentDataType.DOUBLE, Math.max(0.0, extra));
    }

    /**
     * 处理一次实际死亡：
     * <ul>
     *     <li>剩余额外生命足够支付 extraLifeDeathCost 时：优先消耗该点数，死亡计数不变（完全抵消）；</li>
     *     <li>不足时：消耗全部剩余额外生命，并按不足比例增加死亡计数（可产生小数），
     *         生命上限随之只按不足比例扣除。</li>
     * </ul>
     * 已被消耗的额外生命不会自动恢复，之后只能通过再次使用道具补充。
     * 处理完成后立即刷新最大生命，并返回包含初始生命/基础生命/掉落概率的快照。
     */
    public DeathResult handleDeath(Player player) {
        double oldDeaths = deaths(player);
        double oldExtra = storedExtra(player);
        HealthRules.DeathOutcome outcome = rules.resolveDeath(oldDeaths, oldExtra);
        setDeaths(player, outcome.deaths());
        if (Double.compare(outcome.storedExtra(), oldExtra) != 0) {
            setStoredExtra(player, outcome.storedExtra());
        }
        HealthState state = apply(player);
        return new DeathResult(outcome, state);
    }

    /**
     * 饱食度触发：死亡计数 -1（最低为 0）并立即刷新最大生命。
     * 只降低死亡计数，不恢复已经消耗的额外生命。
     *
     * @return 更新后的死亡计数
     */
    public double decrementDeaths(Player player) {
        double next = Math.max(0.0, deaths(player) - 1.0);
        setDeaths(player, next);
        apply(player);
        return next;
    }

    public void reset(Player player) {
        setDeaths(player, 0.0);
        setStoredExtra(player, 0.0);
        apply(player);
    }

    /**
     * 按玩家当前的初始生命（无额外、无扣除时的最大生命）重新计算并应用最大生命。
     *
     * @return 本次计算使用的初始生命、基础生命、额外生命、最大生命与掉落概率
     */
    public HealthState apply(Player player) {
        double deaths = deaths(player);
        double storedExtra = storedExtra(player);
        double extra = rules.effectiveExtra(storedExtra);
        AttributeInstance attribute = player.getAttribute(Attribute.MAX_HEALTH);
        if (attribute == null) {
            plugin.getLogger().warning("无法获取玩家 " + player.getName() + " 的最大生命属性。");
            return new HealthState(0.0, deaths, 0.0, extra, 0.0, 0.0);
        }

        // 暂时移除本插件的修饰符，剩下的就是“无额外生命、无死亡扣除”的生命上限。
        attribute.removeModifier(healthAdjustmentKey);
        double initial = attribute.getValue();
        if (!Double.isFinite(initial) || initial <= 0.0) {
            plugin.getLogger().warning("玩家 " + player.getName() + " 的初始最大生命无效（" + initial
                    + "），无法按公式应用生命上限。");
            return new HealthState(initial, deaths, 0.0, extra, 0.0, 0.0);
        }

        double base = rules.baseHealth(initial, deaths);
        double max = base + extra;
        double multiplier = max / initial - 1.0;
        try {
            attribute.addTransientModifier(new AttributeModifier(healthAdjustmentKey, multiplier,
                    AttributeModifier.Operation.MULTIPLY_SCALAR_1));
        } catch (IllegalArgumentException exception) {
            plugin.getLogger().log(Level.WARNING,
                    "设置玩家 " + player.getName() + " 的最大生命失败（初始生命 " + initial
                            + "，目标值 " + max + "），请检查配置是否超出服务器属性范围。",
                    exception);
            return new HealthState(initial, deaths, base, extra, max, rules.dropChance(initial, max));
        }

        double actualMax = attribute.getValue();
        if (actualMax > 0.0 && player.getHealth() > actualMax) {
            player.setHealth(actualMax);
        }
        if (Math.abs(actualMax - max) > 1.0e-6) {
            plugin.getLogger().fine("玩家 " + player.getName() + " 的实际最大生命 " + actualMax
                    + " 与公式值 " + max + " 不一致（可能受属性上限或其他插件影响）。");
        }
        return new HealthState(initial, deaths, base, extra, max, rules.dropChance(initial, max));
    }

    /**
     * 移除本插件添加到玩家最大生命属性上的临时修饰符（用于插件禁用时恢复）。
     */
    public void removeHealthModifier(Player player) {
        AttributeInstance attribute = player.getAttribute(Attribute.MAX_HEALTH);
        if (attribute != null) {
            attribute.removeModifier(healthAdjustmentKey);
        }
    }

    /**
     * 使用增加生命物品：按额外生命上限增加，超过上限的部分丢弃。
     */
    public AddResult addExtraHealth(Player player, int requested) {
        HealthState before = apply(player);
        double stored = storedExtra(player);
        double gainedExtra = rules.addedExtra(stored, requested);
        if (gainedExtra > 0.0) {
            setStoredExtra(player, rules.effectiveExtra(stored) + gainedExtra);
            HealthState after = apply(player);
            return new AddResult(
                    after.maxHealth() - before.maxHealth(),
                    after.extraHealth(),
                    rules.extraHealthLimit(),
                    after.maxHealth(),
                    false
            );
        }
        return new AddResult(0.0, before.extraHealth(), rules.extraHealthLimit(), before.maxHealth(), true);
    }

    /**
     * @param initialHealth 玩家无额外/无扣除时的生命上限（读取自玩家属性）
     * @param deaths        当前死亡计数
     * @param baseHealth    不含额外生命的基础生命
     * @param extraHealth   当前剩余额外生命（已按上限截断）
     * @param maxHealth     当前最大生命（基础生命 + 额外生命）
     * @param dropChance    按当前最大生命计算的逐件掉落概率（额外生命会计入剩余生命）
     */
    public record HealthState(double initialHealth, double deaths, double baseHealth, double extraHealth,
                              double maxHealth, double dropChance) {
    }

    public record DeathResult(HealthRules.DeathOutcome outcome, HealthState state) {
    }

    /**
     * @param gained      本次使用后“当前最大生命”实际增加的点数
     * @param extraHealth 当前剩余的额外生命
     * @param extraLimit  额外生命上限
     * @param maxHealth   当前最大生命
     * @param atLimit     是否已达到额外生命上限（无法再存入更多额外生命）
     */
    public record AddResult(double gained, double extraHealth, double extraLimit, double maxHealth,
                            boolean atLimit) {
    }
}
