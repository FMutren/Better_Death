package top.fmutren.betterdeath.test;

import top.fmutren.betterdeath.core.DropSelector;
import top.fmutren.betterdeath.core.HealthRules;

import java.util.Random;

/**
 * 不依赖服务端的最小自测：运行 test.ps1 即可编译并执行。
 */
public final class HealthRulesTest {

    public static void main(String[] args) {
        testBaseHealthAndDropChance();
        testExtraLifeAndDeathOffset();
        testExtraLifeCostConfigurable();
        testCustomRules();
        testDropSelectorBasics();
        testDropSelectorExpectation();
        System.out.println("全部自测通过。");
    }

    private static void testBaseHealthAndDropChance() {
        // 每次死亡扣除初始生命的 10%、最低 6、额外上限 6、抵消一次死亡需 2 点
        HealthRules rules = new HealthRules(10.0, 6.0, 6.0, 2.0);
        double initial = 20.0;
        near(rules.healthLossPerDeath(initial), 2.0, 1e-9, "初始 20 时 10% 对应 2 点");
        near(rules.healthLossPercentage(), 10.0, 1e-9, "默认死亡扣除百分比");
        double[] expectedBase = {20, 18, 16, 14, 12, 10, 8, 6, 6, 6, 6};
        double[] expectedChance = {0, 0.1, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.7, 0.7, 0.7};
        for (int deaths = 0; deaths <= 10; deaths++) {
            near(rules.baseHealth(initial, deaths), expectedBase[deaths], 1e-9, "基础生命 deaths=" + deaths);
            near(rules.dropChance(initial, rules.maxHealth(initial, deaths, 0.0)),
                    expectedChance[deaths], 1e-9, "无额外生命时掉落概率 deaths=" + deaths);
        }

        // 初始生命不是固定 20：同样规则对初始生命 30 的玩家应按 30 的 10% 扣除
        near(rules.healthLossPerDeath(30.0), 3.0, 1e-9, "初始 30 时 10% 对应 3 点");
        near(rules.baseHealth(30.0, 1), 27.0, 1e-9, "初始 30 死亡一次");
        near(rules.baseHealth(30.0, 3), 21.0, 1e-9, "初始 30 死亡三次");
        near(rules.baseHealth(30.0, 8), 6.0, 1e-9, "初始 30 下方单独按最低生命保底");
        near(rules.dropChance(30.0, rules.maxHealth(30.0, 1, 0.0)), 0.1, 1e-9,
                "初始 30 死亡一次掉落概率");
        near(rules.maxHealth(30.0, 9, 4.0), 10.0, 1e-9, "初始 30 封底 6 + 剩余额外 4");
        System.out.println("动态初始生命公式与掉落概率：通过");
    }

    private static void testExtraLifeAndDeathOffset() {
        HealthRules rules = new HealthRules(10.0, 6.0, 6.0, 2.0);
        double initial = 20.0;

        // 额外生命不改变基础生命，但会计入当前最大生命，并因此计入掉落概率的“剩余生命”
        near(rules.baseHealth(initial, 10), 6.0, 1e-9, "额外生命不应改变基础生命");
        near(rules.dropChance(initial, rules.maxHealth(initial, 10, 0.0)), 0.7, 1e-9,
                "无额外生命时死亡计数 10 的概率");
        near(rules.maxHealth(initial, 10, 4.0), 10.0, 1e-9, "基础最低 6 + 剩余额外 4");
        near(rules.dropChance(initial, rules.maxHealth(initial, 10, 4.0)), 0.5, 1e-9,
                "额外生命计入剩余生命后概率变为 1 - 10/20 = 50%");
        near(rules.maxHealth(initial, 0, 10.0), 26.0, 1e-9, "额外生命超过上限时按上限截断");
        near(rules.dropChance(initial, rules.maxHealth(initial, 0, 10.0)), 0.0, 1e-9,
                "剩余生命超过初始生命时概率按 0 处理");
        near(rules.maxHealth(initial, 7, 10.0), 12.0, 1e-9, "基础 6 + 额外上限 6");
        near(rules.dropChance(initial, rules.maxHealth(initial, 7, 10.0)), 0.4, 1e-9,
                "额外生命使死亡计数 7 的概率从 70% 降至 40%");
        near(rules.effectiveExtra(10.0), 6.0, 1e-9, "生效额外生命上限");

        // 额外生命足够时优先消耗 2 点抵消一次死亡计数
        check(rules.canOffsetDeath(4.0), "4 点额外生命应能抵消一次死亡");
        near(rules.extraAfterOffset(4.0), 2.0, 1e-9, "抵消后剩余 2 点额外生命");
        HealthRules.DeathOutcome first = rules.resolveDeath(0, 4.0);
        check(first.offset(), "额外生命足够时应抵消死亡计数");
        check(first.deaths() == 0, "抵消后死亡计数不应增加");
        near(first.storedExtra(), 2.0, 1e-9, "抵消后额外生命减少 2 点");
        near(rules.maxHealth(initial, first.deaths(), first.storedExtra()), 22.0, 1e-9,
                "抵消后最大生命为 20 + 2");

        HealthRules.DeathOutcome second = rules.resolveDeath(0, 2.0);
        check(second.offset() && second.deaths() == 0, "恰好 2 点也应能抵消");
        near(second.storedExtra(), 0.0, 1e-9, "2 点全部消耗");

        // 额外生命不足 2 点时：消耗全部剩余额外生命，按不足比例增加死亡计数，
        // 生命上限只扣除“不足比例 * 扣除百分比”。1/2 不足 => 死亡计数 +0.5，扣除 5% 初始生命。
        check(!rules.canOffsetDeath(1.0), "1 点额外生命不足以完全抵消");
        HealthRules.DeathOutcome insufficient = rules.resolveDeath(0, 1.0);
        check(!insufficient.offset(), "不足时不应完全抵消死亡计数");
        near(insufficient.deathCountIncrease(), 0.5, 1e-9, "不足 1/2 应增加 0.5 死亡计数");
        near(insufficient.deaths(), 0.5, 1e-9, "死亡计数变为 0.5");
        near(insufficient.storedExtra(), 0.0, 1e-9, "不足时全部剩余额外生命被消耗");
        near(rules.baseHealth(initial, insufficient.deaths()), 19.0, 1e-9,
                "初始 20 扣除 0.5 * 10% = 5% 后为基础 19");
        near(rules.maxHealth(initial, insufficient.deaths(), insufficient.storedExtra()), 19.0, 1e-9,
                "部分抵消后当前最大生命为 19");
        near(rules.dropChance(initial, rules.maxHealth(initial, insufficient.deaths(), insufficient.storedExtra())),
                0.05, 1e-9, "部分抵消后当前最大生命 19，对应概率为 5%");

        HealthRules.DeathOutcome quarter = rules.resolveDeath(0, 1.5);
        near(quarter.deathCountIncrease(), 0.25, 1e-9, "1.5/2 只不足 1/4");
        near(quarter.deaths(), 0.25, 1e-9, "死亡计数 +0.25");
        near(quarter.storedExtra(), 0.0, 1e-9, "部分抵消仍消耗全部剩余额外生命");
        near(rules.baseHealth(initial, quarter.deaths()), 19.5, 1e-9, "生命上限只扣除 2.5%");

        HealthRules.DeathOutcome noExtra = rules.resolveDeath(0, 0.0);
        near(noExtra.deathCountIncrease(), 1.0, 1e-9, "没有额外生命时不足比例为 100%");
        near(noExtra.deaths(), 1.0, 1e-9, "死亡计数 +1");
        near(rules.baseHealth(initial, noExtra.deaths()), 18.0, 1e-9, "完整扣除 10%");

        // 已消耗的额外生命不会因死亡计数降低而回来了（是否恢复由 HealthService 持久化消耗结果）
        near(rules.maxHealth(initial, 0, second.storedExtra()), 20.0, 1e-9,
                "消耗完的额外生命不会由基础生命恢复");

        // 额外生命计入剩余生命（当前最大生命），会降低掉落概率
        HealthRules.DeathOutcome offsetAtTwo = rules.resolveDeath(2, 4.0);
        check(offsetAtTwo.offset() && offsetAtTwo.deaths() == 2, "额外生命抵消不应影响已有死亡计数");
        near(rules.dropChance(initial, rules.maxHealth(initial, offsetAtTwo.deaths(), offsetAtTwo.storedExtra())),
                0.1, 1e-9, "完全抵消后剩余额外生命 2，当前最大生命 18，对应概率 10%");

        near(rules.addedExtra(0.0, 4), 4.0, 1e-9, "从 0 增加到 4");
        near(rules.addedExtra(4.0, 4), 2.0, 1e-9, "从 4 增加到上限 6");
        near(rules.addedExtra(6.0, 2), 0.0, 1e-9, "已达上限不再增加");
        near(rules.addedExtra(8.0, 2), 0.0, 1e-9, "存储值高于上限时不增加");
        System.out.println("额外生命抵消死亡计数：通过");
    }

    private static void testExtraLifeCostConfigurable() {
        HealthRules rules = new HealthRules(10.0, 6.0, 6.0, 3.0);
        check(!rules.canOffsetDeath(2.9), "消费 3 点时 2.9 点不足以完全抵消");
        check(rules.canOffsetDeath(3.0), "恰好 3 点应能完全抵消");
        near(rules.extraAfterOffset(4.0), 1.0, 1e-9, "4 点 - 3 点 = 1 点");
        HealthRules.DeathOutcome offset = rules.resolveDeath(5, 4.0);
        check(offset.offset() && offset.deaths() == 5, "完全抵消时死亡计数不变");
        near(offset.storedExtra(), 1.0, 1e-9, "完全抵消后剩余 1 点");

        // 消耗 3 点时只有 1 点额外生命：不足 2/3，死亡计数 +2/3，生命上限扣除 (2/3)*10% 初始生命
        HealthRules.DeathOutcome partial = rules.resolveDeath(0, 1.0);
        check(!partial.offset(), "不足 3 点时不能完全抵消");
        near(partial.deathCountIncrease(), 2.0 / 3.0, 1e-9, "不足比例 2/3");
        near(partial.deaths(), 2.0 / 3.0, 1e-9, "死亡计数增加 2/3");
        near(partial.storedExtra(), 0.0, 1e-9, "消耗全部 1 点额外生命");
        near(rules.baseHealth(20.0, partial.deaths()), 20.0 - (2.0 / 3.0) * 2.0, 1e-9,
                "生命上限扣除 (2/3)*10%");

        HealthRules zeroCost = new HealthRules(10.0, 6.0, 6.0, 0.0);
        check(!zeroCost.canOffsetDeath(10.0), "抵消消耗为 0 时不启用额外抵消");
        HealthRules.DeathOutcome noOffset = zeroCost.resolveDeath(0, 10.0);
        check(!noOffset.offset() && noOffset.deaths() == 1, "抵消关闭时死亡计数正常 +1");
        near(noOffset.storedExtra(), 10.0, 1e-9, "抵消关闭时额外生命不被消耗");
        System.out.println("额外抵消消耗与部分抵消：通过");
    }

    private static void testCustomRules() {
        // 初始生命 30、每次死亡扣除 20%（6 点）、最低 10、额外上限 10、抵消一次死亡需 3 点
        HealthRules rules = new HealthRules(20.0, 10.0, 10.0, 3.0);
        double initial = 30.0;
        near(rules.healthLossPerDeath(initial), 6.0, 1e-9, "自定义每次死亡点数");
        near(rules.baseHealth(initial, 0), 30.0, 1e-9, "自定义初始生命");
        near(rules.baseHealth(initial, 1), 24.0, 1e-9, "自定义死亡一次");
        near(rules.baseHealth(initial, 3), 12.0, 1e-9, "自定义死亡三次");
        near(rules.baseHealth(initial, 4), 10.0, 1e-9, "自定义最低生命");
        near(rules.baseHealth(initial, 9), 10.0, 1e-9, "自定义最低生命封底");
        near(rules.dropChance(initial, rules.maxHealth(initial, 4, 0.0)), 1.0 - 10.0 / 30.0, 1e-9,
                "自定义掉落概率");
        near(rules.addedExtra(8.0, 5), 2.0, 1e-9, "自定义额外上限");
        near(rules.maxHealth(initial, 5, 6.0), 16.0, 1e-9, "自定义基础最低 10 + 剩余额外 6");
        near(rules.maxHealth(initial, 4, 6.0), 16.0, 1e-9, "自定义死亡 4 次时 10 + 6");
        near(rules.maxHealth(initial, 0, 10.0), 40.0, 1e-9, "自定义初始 30 + 额外上限 10");
        HealthRules.DeathOutcome offset = rules.resolveDeath(0, 5.0);
        check(offset.offset() && offset.deaths() == 0, "自定义抵消消耗生效");
        near(offset.storedExtra(), 2.0, 1e-9, "自定义 5 - 3 = 2");
        HealthRules.DeathOutcome insufficient = rules.resolveDeath(0, 2.0);
        near(insufficient.deathCountIncrease(), 1.0 / 3.0, 1e-9, "自定义不足 3 点中的 1 点，比例为 1/3");
        near(insufficient.deaths(), 1.0 / 3.0, 1e-9, "自定义死亡计数增加 1/3");
        near(insufficient.storedExtra(), 0.0, 1e-9, "自定义部分抵消消耗全部额外生命");
        near(rules.baseHealth(initial, insufficient.deaths()), 28.0, 1e-9,
                "初始 30 扣除 (1/3)*20% 后为基础 28");
        near(new HealthRules(10.0, 25.0, 6.0, 2.0).baseHealth(20.0, 0), 25.0, 1e-9,
                "最低生命可高于玩家当前初始生命并作为保底");
        near(new HealthRules(150.0, 6.0, 6.0, 2.0).healthLossPercentage(), 100.0, 1e-9,
                "死亡扣除百分比最多 100%");
        System.out.println("自定义参数：通过");
    }

    private static void testDropSelectorBasics() {
        Random random = new Random(1L);
        check(DropSelector.select(0, 0.5, random).length == 0, "n=0 应返回空数组");
        check(count(DropSelector.select(7, 0.0, random)) == 0, "概率 0 不应掉落");
        check(count(DropSelector.select(7, 1.0, random)) == 7, "概率 1 应全部掉落");
        check(count(DropSelector.select(7, 1.5, random)) == 7, "概率大于 1 应全部掉落");
        check(count(DropSelector.select(7, -0.2, random)) == 0, "负概率不应掉落");

        // 0.37 * 10 = 3.7：掉落件数只可能是 3 或 4
        Random sequence = new Random(12345L);
        boolean sawThree = false;
        boolean sawFour = false;
        for (int trial = 0; trial < 300; trial++) {
            int dropped = count(DropSelector.select(10, 0.37, sequence));
            check(dropped == 3 || dropped == 4, "期望 3.7 时件数应只取 3 或 4，实际 " + dropped);
            if (dropped == 3) {
                sawThree = true;
            } else {
                sawFour = true;
            }
        }
        check(sawThree && sawFour, "小数部分应同时产生 3 和 4 两种结果");

        // 0.3 * 10 = 3.0：件数固定为 3
        for (int trial = 0; trial < 50; trial++) {
            int dropped = count(DropSelector.select(10, 0.30, sequence));
            check(dropped == 3, "期望 3.0 时件数应固定为 3，实际 " + dropped);
        }
        System.out.println("掉落抽样边界：通过");
    }

    private static void testDropSelectorExpectation() {
        int n = 10;
        double chance = 0.37;
        int trials = 300_000;
        Random random = new Random(20261223L);
        long totalDropped = 0;
        int[] hits = new int[n];
        for (int trial = 0; trial < trials; trial++) {
            boolean[] selected = DropSelector.select(n, chance, random);
            int count = 0;
            for (int i = 0; i < n; i++) {
                if (selected[i]) {
                    count++;
                    hits[i]++;
                }
            }
            totalDropped += count;
        }
        double meanCount = (double) totalDropped / trials;
        near(meanCount, chance * n, 0.02, "总掉落件数期望应等于概率 * 物品数量");
        for (int i = 0; i < n; i++) {
            double marginal = (double) hits[i] / trials;
            near(marginal, chance, 0.01, "第 " + i + " 件物品的边际掉落概率");
        }
        System.out.println("掉落抽样期望：通过（平均件数 " + String.format("%.4f", meanCount) + "，目标 3.7）");
    }

    private static int count(boolean[] values) {
        int count = 0;
        for (boolean value : values) {
            if (value) {
                count++;
            }
        }
        return count;
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void near(double actual, double expected, double tolerance, String message) {
        if (Math.abs(actual - expected) > tolerance) {
            throw new AssertionError(message + "：期望 " + expected + "，实际 " + actual);
        }
    }
}
