package top.fmutren.betterdeath.core;

/**
 * 生命上限、额外生命与掉落概率的纯计算逻辑（不依赖 Bukkit，便于单独测试）。
 *
 * 单位说明：1 颗心 = 2 点生命。
 * <ul>
 *     <li>初始生命：玩家在没有额外生命且没有任何死亡扣除时的生命上限，
 *         由调用方按玩家实际 MAX_HEALTH 属性传入，不是固定配置值</li>
 *     <li>每次死亡扣除：初始生命 * health_loss_percentage / 100 点</li>
 *     <li>基础生命（死亡计数扣除后的生命上限，不含额外生命）：
 *         max(min_health, 初始生命 - 死亡计数 * 每次死亡扣除)</li>
 *     <li>额外生命 = min(剩余额外生命, extra_health_limit)</li>
 *     <li>当前最大生命 = 基础生命 + 额外生命</li>
 *     <li>掉落概率 = clamp(1 - 当前最大生命 / 初始生命, 0, 1)</li>
 * </ul>
 *
 * 额外生命像额外的“命”：
 * <ul>
 *     <li>剩余额外生命不少于 extra_life_death_cost 时，优先消耗该点数并完全抵消本次死亡计数；</li>
 *     <li>不足时消耗全部剩余额外生命，并按不足比例增加死亡计数：
 *         (extra_life_death_cost - 剩余额外生命) / extra_life_death_cost；
 *         因此生命上限也只按“不足比例 * health_loss_percentage”下降。
 *         死亡计数支持小数，例如需要 2 点但只有 1 点时增加 0.5。</li>
 * </ul>
 * 已经被消耗的额外生命不会因为死亡计数降低或重生而恢复，只能再次使用道具获得。
 * 额外生命不计入初始生命和基础生命计算，但会计入当前最大生命；掉落概率的“剩余生命”
 * 使用当前最大生命（包含剩余额外生命），因此额外生命会降低掉落概率。
 */
public final class HealthRules {

    private final double healthLossPercentage;
    private final double minHealth;
    private final double extraHealthLimit;
    private final double extraLifeDeathCost;

    public HealthRules(double healthLossPercentage, double minHealth,
                       double extraHealthLimit, double extraLifeDeathCost) {
        this.healthLossPercentage = Double.isFinite(healthLossPercentage)
                ? Math.min(100.0, Math.max(0.0, healthLossPercentage))
                : 10.0;
        this.minHealth = Double.isFinite(minHealth) ? Math.max(0.0, minHealth) : 6.0;
        this.extraHealthLimit = Double.isFinite(extraHealthLimit) ? Math.max(0.0, extraHealthLimit) : 0.0;
        this.extraLifeDeathCost = Double.isFinite(extraLifeDeathCost) ? Math.max(0.0, extraLifeDeathCost) : 2.0;
    }

    /**
     * 每次死亡从初始生命中扣除的点数（百分比换算后的实际点数）。
     */
    public double healthLossPerDeath(double initialHealth) {
        if (!(initialHealth > 0.0)) {
            return 0.0;
        }
        return initialHealth * healthLossPercentage / 100.0;
    }

    /**
     * 基础生命（不含额外生命，用于公式展示和当前最大生命计算）。
     * deaths 支持小数：不足比例的死亡只增加对应的分数。
     */
    public double baseHealth(double initialHealth, double deaths) {
        if (!(initialHealth > 0.0)) {
            return 0.0;
        }
        double safeDeaths = Double.isFinite(deaths) ? Math.max(0.0, deaths) : 0.0;
        return Math.max(minHealth, initialHealth - safeDeaths * healthLossPerDeath(initialHealth));
    }

    /**
     * 把剩余额外生命按当前配置的上限截断后的生效值。
     */
    public double effectiveExtra(double storedExtra) {
        if (!Double.isFinite(storedExtra) || storedExtra <= 0.0) {
            return 0.0;
        }
        return Math.min(storedExtra, extraHealthLimit);
    }

    /**
     * 当前最大生命 = 基础生命 + 剩余额外生命。
     */
    public double maxHealth(double initialHealth, double deaths, double storedExtra) {
        return baseHealth(initialHealth, deaths) + effectiveExtra(storedExtra);
    }

    /**
     * 逐件掉落概率：1 - 剩余生命 / 初始生命。
     * 这里传入的是当前最大生命（基础生命 + 剩余额外生命）；额外生命不计入基础生命，
     * 但会计入“剩余生命”，因此会降低掉落概率。当前最大生命超过初始生命时概率按 0 处理。
     */
    public double dropChance(double initialHealth, double remainingHealth) {
        if (!(initialHealth > 0.0)) {
            return 0.0;
        }
        double remaining = Double.isFinite(remainingHealth) ? Math.max(0.0, remainingHealth) : 0.0;
        double chance = 1.0 - remaining / initialHealth;
        return Math.max(0.0, Math.min(1.0, chance));
    }

    /**
     * 本次使用物品实际能增加的额外生命（不超过上限）。
     */
    public double addedExtra(double currentStoredExtra, int requested) {
        if (requested <= 0) {
            return 0.0;
        }
        double currentEffective = effectiveExtra(currentStoredExtra);
        double target = Math.min(extraHealthLimit, currentEffective + requested);
        return Math.max(0.0, target - currentEffective);
    }

    /**
     * 剩余额外生命是否足够完全抵消本次死亡的死亡计数增加。
     */
    public boolean canOffsetDeath(double storedExtra) {
        return extraLifeDeathCost > 0.0
                && effectiveExtra(storedExtra) + 1e-9 >= extraLifeDeathCost;
    }

    /**
     * 完全抵消一次死亡后剩余的额外生命。
     */
    public double extraAfterOffset(double storedExtra) {
        return Math.max(0.0, effectiveExtra(storedExtra) - extraLifeDeathCost);
    }

    /**
     * 计算一次死亡后的状态：
     * <ul>
     *     <li>剩余额外生命足够支付 extraLifeDeathCost：消耗该点数，死亡计数不变，额外生命保留扣除后的值；</li>
     *     <li>不足：消耗全部剩余额外生命，死亡计数增加
     *         (extraLifeDeathCost - 剩余额外生命) / extraLifeDeathCost；</li>
     *     <li>extraLifeDeathCost 不大于 0（不启用抵消）：死亡计数 +1，额外生命不变。</li>
     * </ul>
     *
     * @return 新的死亡计数、剩余额外生命、是否完全抵消以及本次增加的死亡计数
     */
    public DeathOutcome resolveDeath(double deaths, double storedExtra) {
        double currentDeaths = Double.isFinite(deaths) ? Math.max(0.0, deaths) : 0.0;
        double extra = effectiveExtra(storedExtra);
        if (extraLifeDeathCost <= 0.0) {
            return new DeathOutcome(currentDeaths + 1.0, storedExtra, false, 1.0);
        }
        if (extra + 1e-9 >= extraLifeDeathCost) {
            return new DeathOutcome(currentDeaths, Math.max(0.0, extra - extraLifeDeathCost), true, 0.0);
        }
        double increase = Math.min(1.0, (extraLifeDeathCost - extra) / extraLifeDeathCost);
        return new DeathOutcome(currentDeaths + increase, 0.0, false, increase);
    }

    /**
     * @param deaths             新的死亡计数（支持小数）
     * @param storedExtra        新的剩余额外生命
     * @param offset             是否完全抵消了本次死亡计数
     * @param deathCountIncrease 本次增加的死亡计数（完全抵消为 0，不足时为不足比例）
     */
    public record DeathOutcome(double deaths, double storedExtra, boolean offset, double deathCountIncrease) {
    }

    public double healthLossPercentage() {
        return healthLossPercentage;
    }

    public double minHealth() {
        return minHealth;
    }

    public double extraHealthLimit() {
        return extraHealthLimit;
    }

    public double extraLifeDeathCost() {
        return extraLifeDeathCost;
    }
}
