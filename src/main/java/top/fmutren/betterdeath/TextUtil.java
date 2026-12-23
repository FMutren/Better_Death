package top.fmutren.betterdeath;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

public final class TextUtil {

    private TextUtil() {
    }

    /**
     * 把配置中的 & 颜色代码转换为 Bukkit 可显示的颜色代码。
     */
    public static String color(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        // 只转换 Minecraft 旧版颜色/格式代码，避免依赖已过时的 ChatColor。
        String codes = "0123456789abcdefklmnorABCDEFKLMNOR";
        char[] chars = input.toCharArray();
        for (int i = 0; i < chars.length - 1; i++) {
            if (chars[i] == '&' && codes.indexOf(chars[i + 1]) >= 0) {
                chars[i] = '§';
            }
        }
        return new String(chars);
    }

    /**
     * 显示生命值等数字：整数不显示小数，非整数最多保留两位小数。
     */
    public static String number(double value) {
        if (Math.abs(value - Math.rint(value)) < 1e-9) {
            return Long.toString(Math.round(value));
        }
        DecimalFormat format = new DecimalFormat("0.##", DecimalFormatSymbols.getInstance(Locale.ROOT));
        return format.format(value);
    }

    /**
     * 把 0~1 的比例显示为百分比。
     */
    public static String percent(double ratio) {
        return number(ratio * 100.0) + "%";
    }
}
