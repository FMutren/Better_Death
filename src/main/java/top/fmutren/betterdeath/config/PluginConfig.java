package top.fmutren.betterdeath.config;

import net.momirealms.craftengine.bukkit.api.CraftEngineItems;
import net.momirealms.craftengine.bukkit.item.BukkitItemDefinition;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.inventory.ItemStack;
import top.fmutren.betterdeath.BetterDeathPlugin;
import top.fmutren.betterdeath.TextUtil;
import top.fmutren.betterdeath.core.HealthRules;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

public final class PluginConfig {

    public static final double DEFAULT_HEALTH_LOSS_PERCENTAGE = 10.0;
    public static final double DEFAULT_MIN_HEALTH = 6.0;
    public static final double DEFAULT_EXTRA_HEALTH_LIMIT = 6.0;
    public static final double DEFAULT_EXTRA_LIFE_DEATH_COST = 2.0;

    public static final String DEFAULT_FOOD_MESSAGE = "&6充盈的食物让你感到精力充沛。";
    public static final String DEFAULT_DROPPED_ITEMS_MESSAGE = "你掉落了：%items%";
    public static final String DEFAULT_HEART_ITEM_USED_MESSAGE =
            "&a生命上限提升了 %amount% 点，当前上限：%max_health% 点（额外 %extra_health%/%extra_limit% 点）。";
    public static final String DEFAULT_HEART_ITEM_AT_LIMIT_MESSAGE =
            "&e额外生命已达到上限（%extra_limit% 点），无法继续提升。";

    private final Logger logger;
    private final HealthRules rules;
    /** 配置文件中解析出的列表项（尚未校验 CraftEngine 中是否存在）。 */
    private final Map<String, Integer> configuredHeartItems;
    /** 校验后实际生效的物品：完整 CraftEngine 物品 ID -> 增加的生命值。 */
    private volatile Map<String, Integer> increaseHeartItems = Collections.emptyMap();
    private final boolean dropEnabled;
    private final boolean keepBindingCurseItems;
    private final String foodMessage;
    private final String droppedItemsMessage;
    private final String heartItemUsedMessage;
    private final String heartItemAtLimitMessage;
    private boolean ceWarningLogged;

    private PluginConfig(Logger logger,
                         HealthRules rules,
                         Map<String, Integer> configuredHeartItems,
                         boolean dropEnabled,
                         boolean keepBindingCurseItems,
                         String foodMessage,
                         String droppedItemsMessage,
                         String heartItemUsedMessage,
                         String heartItemAtLimitMessage) {
        this.logger = logger;
        this.rules = rules;
        this.configuredHeartItems = Collections.unmodifiableMap(configuredHeartItems);
        this.dropEnabled = dropEnabled;
        this.keepBindingCurseItems = keepBindingCurseItems;
        this.foodMessage = foodMessage;
        this.droppedItemsMessage = droppedItemsMessage;
        this.heartItemUsedMessage = heartItemUsedMessage;
        this.heartItemAtLimitMessage = heartItemAtLimitMessage;
    }

    public static PluginConfig load(BetterDeathPlugin plugin) {
        FileConfiguration config = plugin.getConfig();
        Logger log = plugin.getLogger();

        if (config.isSet("initial_health")) {
            log.warning("配置项 initial_health 已移除：初始生命现在实时读取玩家在无额外生命、无死亡扣除时的最大生命，"
                    + "不再使用固定配置值。");
        }
        double lossPercentage = readHealthLossPercentage(config, log);
        double min = readNumber(config, "min_health", DEFAULT_MIN_HEALTH, log, 1.0);
        double extraLimit = readNumber(config, "extra_health_limit", DEFAULT_EXTRA_HEALTH_LIMIT, log, 0.0);
        double extraLifeCost = readNumber(config, "extra_life_death_cost", DEFAULT_EXTRA_LIFE_DEATH_COST, log, 0.0);
        if (extraLifeCost <= 0.0) {
            log.warning("extra_life_death_cost 必须大于 0，已使用默认值 "
                    + TextUtil.number(DEFAULT_EXTRA_LIFE_DEATH_COST) + "。");
            extraLifeCost = DEFAULT_EXTRA_LIFE_DEATH_COST;
        }

        HealthRules rules = new HealthRules(lossPercentage, min, extraLimit, extraLifeCost);
        Map<String, Integer> items = readConfiguredHeartItems(config, log);
        boolean dropEnabled = config.getBoolean("drop.enabled", true);
        boolean keepBindingCurseItems = config.getBoolean("drop.keep_binding_curse_items", false);

        String foodMessage = coloredOrDefault(config, "food.message", DEFAULT_FOOD_MESSAGE);
        String droppedItemsMessage = config.getString("messages.dropped_items", DEFAULT_DROPPED_ITEMS_MESSAGE);
        if (droppedItemsMessage == null) {
            droppedItemsMessage = DEFAULT_DROPPED_ITEMS_MESSAGE;
        }
        String usedMessage = coloredOrDefault(config, "messages.heart_item_used", DEFAULT_HEART_ITEM_USED_MESSAGE);
        String atLimitMessage = coloredOrDefault(config, "messages.heart_item_at_limit", DEFAULT_HEART_ITEM_AT_LIMIT_MESSAGE);

        return new PluginConfig(log, rules, items, dropEnabled, keepBindingCurseItems,
                foodMessage, droppedItemsMessage, usedMessage, atLimitMessage);
    }

    /**
     * 读取死亡扣除百分比。旧配置 health_loss_per_death 为固定点数，在初始生命动态读取后
     * 无法换算成统一百分比，因此只提示改用新配置项。
     */
    private static double readHealthLossPercentage(FileConfiguration config, Logger log) {
        if (config.isSet("health_loss_per_death")) {
            log.warning("配置项 health_loss_per_death（固定点数）已不再使用；现在按初始生命百分比扣除。"
                    + "请改用 health_loss_percentage（默认 10.0）。");
        }
        double value = readNumber(config, "health_loss_percentage",
                DEFAULT_HEALTH_LOSS_PERCENTAGE, log, 0.0);
        if (value > 100.0) {
            log.warning("health_loss_percentage 不能超过 100，已自动调整为 100。");
            value = 100.0;
        }
        return value;
    }

    private static double readNumber(FileConfiguration config, String path, double defaultValue, Logger log, double minimum) {
        Object raw = config.get(path);
        if (raw == null) {
            return defaultValue;
        }
        if (!(raw instanceof Number number)) {
            log.warning("配置项 " + path + " 应为数字，当前值无效，已使用默认值 " + TextUtil.number(defaultValue) + "。");
            return defaultValue;
        }
        double value = number.doubleValue();
        if (!Double.isFinite(value) || value < minimum) {
            log.warning("配置项 " + path + " 必须是不小于 " + TextUtil.number(minimum) + " 的数字，当前值无效，已使用默认值 "
                    + TextUtil.number(defaultValue) + "。");
            return defaultValue;
        }
        return value;
    }

    private static String coloredOrDefault(FileConfiguration config, String path, String defaultValue) {
        String value = config.getString(path, defaultValue);
        if (value == null) {
            value = defaultValue;
        }
        return TextUtil.color(value);
    }

    private static Map<String, Integer> readConfiguredHeartItems(FileConfiguration config, Logger log) {
        Map<String, Integer> result = new LinkedHashMap<>();
        if (!config.isSet("increase_heart_item")) {
            return result;
        }

        // 仅支持列表写法；空的映射 {} 也视为空配置。
        ConfigurationSection section = config.getConfigurationSection("increase_heart_item");
        if (section != null) {
            if (!section.getKeys(false).isEmpty()) {
                log.warning("increase_heart_item 仅支持列表写法（每项一个 \"物品ID\": 增加生命值），当前映射写法已忽略。");
            }
            return result;
        }

        Object root = config.get("increase_heart_item");
        if (!(root instanceof List<?> list)) {
            if (root != null) {
                log.warning("increase_heart_item 仅支持列表写法（每项一个 \"物品ID\": 增加生命值），当前配置无效。");
            }
            return result;
        }

        for (Object element : list) {
            if (element == null) {
                continue;
            }
            if (element instanceof Map<?, ?> map) {
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    registerItem(String.valueOf(entry.getKey()), entry.getValue(), result, log);
                }
            } else {
                log.warning("increase_heart_item 列表项应为“物品ID: 增加生命值”映射，已忽略：" + element);
            }
        }
        return result;
    }

    private static void registerItem(String rawId, Object rawAmount, Map<String, Integer> result, Logger log) {
        String id = rawId.trim().toLowerCase(Locale.ROOT);
        if (id.isEmpty()) {
            log.warning("increase_heart_item 中存在空的物品 ID，已忽略。");
            return;
        }
        int amount = parsePositiveInt(rawAmount);
        if (amount <= 0) {
            log.warning("increase_heart_item 中物品 " + rawId + " 的增加值应为正整数（生命值点数），已忽略。");
            return;
        }
        Integer previous = result.put(id, amount);
        if (previous != null) {
            log.warning("increase_heart_item 中物品 " + id + " 重复配置，使用后一个值 " + amount
                    + "（之前为 " + previous + "）。");
        }
    }

    private static int parsePositiveInt(Object raw) {
        if (raw instanceof Number number) {
            double value = number.doubleValue();
            if (Double.isFinite(value) && value == Math.rint(value) && value >= 1.0 && value <= Integer.MAX_VALUE) {
                return (int) value;
            }
            return -1;
        }
        if (raw instanceof String text) {
            try {
                int value = Integer.parseInt(text.trim());
                return value > 0 ? value : -1;
            } catch (NumberFormatException ignored) {
                return -1;
            }
        }
        return -1;
    }

    /**
     * 在 CraftEngine 物品加载完成后解析配置的生效物品：
     * <ul>
     *     <li>先按 CraftEngine 自定义物品 ID 查找，找到则使用 CE 的完整 ID；</li>
     *     <li>CE 中找不到时，按原版物品匹配：既支持完整 ID（如 minecraft:diamond），
     *         也支持使用配置 ID 冒号后的物品名回退到对应原版材质；</li>
     *     <li>CE 和原版都找不到时在控制台提示并跳过。</li>
     * </ul>
     * 可重复调用（CraftEngine 重载后会自动重新校验）。
     */
    public synchronized void validateHeartItems() {
        Map<String, Integer> resolved = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : configuredHeartItems.entrySet()) {
            String configuredId = entry.getKey();
            String canonicalId = null;
            boolean ceLookupFailed = false;
            try {
                BukkitItemDefinition definition = CraftEngineItems.byId(configuredId);
                if (definition != null) {
                    Key id = definition.id();
                    canonicalId = (id.namespace() + ":" + id.value()).toLowerCase(Locale.ROOT);
                }
            } catch (Throwable throwable) {
                ceLookupFailed = true;
                logger.warning("查找 CraftEngine 物品 " + configuredId + " 失败：" + throwable);
            }

            if (canonicalId == null) {
                canonicalId = vanillaItemId(configuredId);
            }
            if (canonicalId == null) {
                if (!ceLookupFailed) {
                    logger.warning("未找到 CraftEngine 物品 " + configuredId
                            + "，且不是有效的原版物品，已跳过该配置项。");
                } else {
                    logger.warning("无法解析物品 " + configuredId
                            + "（CraftEngine 查询失败且不是有效的原版物品），已跳过该配置项。");
                }
                continue;
            }

            Integer previous = resolved.put(canonicalId, entry.getValue());
            if (previous != null) {
                logger.warning("increase_heart_item 中多个 ID 指向同一个物品 " + canonicalId
                        + "，使用后一个值 " + entry.getValue() + "（之前为 " + previous + "）。");
            }
        }
        this.increaseHeartItems = Collections.unmodifiableMap(resolved);
    }

    /**
     * 解析原版物品 ID：先用完整配置 ID 匹配（支持 minecraft:diamond 与 diamond），
     * 失败后再用配置 ID 冒号后的物品名匹配（例如 myitems:diamond -> diamond）。
     *
     * @return 完整的原版物品 ID；不是有效的原版物品时返回 null
     */
    private static String vanillaItemId(String configuredId) {
        Material material = matchVanillaMaterial(configuredId);
        if (material == null) {
            int separator = configuredId.indexOf(':');
            if (separator >= 0) {
                material = matchVanillaMaterial(configuredId.substring(separator + 1));
            }
        }
        if (material == null || material.isAir() || !material.isItem()) {
            return null;
        }
        return material.getKey().toString().toLowerCase(Locale.ROOT);
    }

    private static Material matchVanillaMaterial(String id) {
        String lookup = id.startsWith("minecraft:") ? id.substring("minecraft:".length()) : id;
        return Material.matchMaterial(lookup);
    }

    /**
     * 按物品 ID 查找使用后增加的额外生命值：
     * <ul>
     *     <li>CraftEngine 自定义物品：优先按其 CE 物品 ID 匹配；</li>
     *     <li>CE 物品未在生效列表中（不存在或未配置）时，退回其底层原版材质 ID 匹配；</li>
     *     <li>非 CE 的原版物品：按其原版材质 ID 匹配。</li>
     * </ul>
     * 未在生效列表中的配置项已在 validateHeartItems() 中跳过。
     *
     * @return 增加的额外生命值；不在生效列表中时返回 null
     */
    public Integer heartItemBonus(ItemStack item) {
        Map<String, Integer> active = this.increaseHeartItems;
        if (item == null || item.getType().isAir() || active.isEmpty()) {
            return null;
        }
        Key key = null;
        try {
            key = CraftEngineItems.getCustomItemId(item);
        } catch (Throwable throwable) {
            if (!ceWarningLogged) {
                ceWarningLogged = true;
                logger.warning("读取 CraftEngine 物品 ID 失败，将按原版物品 ID 匹配：" + throwable);
            }
        }
        if (key != null) {
            String itemId = (key.namespace() + ":" + key.value()).toLowerCase(Locale.ROOT);
            Integer bonus = active.get(itemId);
            if (bonus != null) {
                return bonus;
            }
        }
        // CE 物品未命中或不是 CE 自定义物品时，退回底层原版材质 ID。
        String vanillaId = item.getType().getKey().toString().toLowerCase(Locale.ROOT);
        return active.get(vanillaId);
    }

    public HealthRules rules() {
        return rules;
    }

    /**
     * 当前实际生效（已通过 CraftEngine 校验）的生命物品。
     */
    public Map<String, Integer> increaseHeartItems() {
        return increaseHeartItems;
    }

    /**
     * 配置文件中列出的全部生命物品（含尚未在 CraftEngine 中找到的项）。
     */
    public Map<String, Integer> configuredHeartItems() {
        return configuredHeartItems;
    }

    public boolean dropEnabled() {
        return dropEnabled;
    }

    public boolean keepBindingCurseItems() {
        return keepBindingCurseItems;
    }

    public String foodMessage() {
        return foodMessage;
    }

    public String droppedItemsMessage() {
        return droppedItemsMessage;
    }

    public String heartItemUsedMessage() {
        return heartItemUsedMessage;
    }

    public String heartItemAtLimitMessage() {
        return heartItemAtLimitMessage;
    }
}
