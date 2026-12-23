package top.fmutren.betterdeath.core;

import java.util.Arrays;
import java.util.Random;

/**
 * 死亡掉落的抽样工具。
 *
 * 不使用“逐件独立掷骰”的 O(n) 次随机，而是先抽一次随机数决定掉落件数 k，
 * 再从 n 个物品中随机抽 k 个下标：
 * <ol>
 *     <li>期望掉落件数 E[k] = 概率 * n；令 k = floor(E[k])，再以概率 frac(E[k]) 加 1。
 *         因此 E[k] 精确等于 概率 * n。</li>
 *     <li>在 n 个下标中无放回地随机选 k 个，每个物品被抽中的边际概率为 E[k] / n = 概率。</li>
 * </ol>
 * 与逐件独立判定相比，随机调用次数由 n 次降为至多 1 + k 次（n 通常不超过 41），
 * 且保留“每件物品以设定概率掉落、总件数期望等于概率 * 物品总数”的性质。
 * 注意：这是不放回抽样，同一场死亡中各物品是否掉落不是相互独立的。
 */
public final class DropSelector {

    private DropSelector() {
    }

    /**
     * @param n      身上待掉落的物品件数（按 ItemStack 条目计，堆叠算一件）
     * @param chance 每件物品的掉落概率
     * @param random 随机数源
     * @return 长度 n 的布尔数组，true 表示对应下标的物品应当掉落
     */
    public static boolean[] select(int n, double chance, Random random) {
        if (n <= 0) {
            return new boolean[0];
        }
        if (!(chance > 0.0)) {
            return new boolean[n];
        }
        if (chance >= 1.0) {
            boolean[] all = new boolean[n];
            Arrays.fill(all, true);
            return all;
        }

        double expected = chance * n;
        int guarantee = (int) Math.floor(expected);
        double fraction = expected - guarantee;
        int count = guarantee;
        if (fraction > 0.0 && random.nextDouble() < fraction) {
            count++;
        }
        if (count > n) {
            count = n;
        }
        if (count <= 0) {
            return new boolean[n];
        }
        if (count >= n) {
            boolean[] all = new boolean[n];
            Arrays.fill(all, true);
            return all;
        }

        // 部分 Fisher-Yates：只打乱前 count 个位置，选出 count 个不重复下标
        int[] indices = new int[n];
        for (int i = 0; i < n; i++) {
            indices[i] = i;
        }
        for (int i = 0; i < count; i++) {
            int j = i + random.nextInt(n - i);
            int tmp = indices[i];
            indices[i] = indices[j];
            indices[j] = tmp;
        }

        boolean[] selected = new boolean[n];
        for (int i = 0; i < count; i++) {
            selected[indices[i]] = true;
        }
        return selected;
    }
}
