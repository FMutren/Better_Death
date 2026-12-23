package top.fmutren.betterdeath.command;

import org.bukkit.Bukkit;
import org.bukkit.GameRules;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import top.fmutren.betterdeath.BetterDeathPlugin;
import top.fmutren.betterdeath.TextUtil;
import top.fmutren.betterdeath.core.HealthRules;
import top.fmutren.betterdeath.service.HealthService;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class BetterDeathCommand implements CommandExecutor, TabCompleter {

    private static final String PERMISSION = "betterdeath.admin";
    private static final String USAGE = "§e用法: /betterdeath reload | info [玩家] | reset <玩家>";

    private final BetterDeathPlugin plugin;

    public BetterDeathCommand(BetterDeathPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission(PERMISSION)) {
            sender.sendMessage(TextUtil.color("&c你没有权限使用该命令。"));
            return true;
        }
        if (args.length == 0) {
            sender.sendMessage(USAGE);
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "reload" -> {
                plugin.reloadPluginConfig();
                sender.sendMessage(TextUtil.color("&aBetter_Death 配置已重新加载，已按新配置刷新在线玩家。"));
            }
            case "info" -> {
                Player target = resolveTarget(sender, args);
                if (target == null) {
                    return true;
                }
                showInfo(sender, target);
            }
            case "reset" -> {
                if (args.length < 2) {
                    sender.sendMessage(USAGE);
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) {
                    sender.sendMessage(TextUtil.color("&c玩家 " + args[1] + " 不在线，重置需要玩家在线。"));
                    return true;
                }
                plugin.healthService().reset(target);
                sender.sendMessage(TextUtil.color("&a已重置玩家 " + target.getName() + " 的死亡计数与额外生命。"));
            }
            default -> sender.sendMessage(USAGE);
        }
        return true;
    }

    private Player resolveTarget(CommandSender sender, String[] args) {
        if (args.length >= 2) {
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(TextUtil.color("&c玩家 " + args[1] + " 不在线。"));
            }
            return target;
        }
        if (sender instanceof Player player) {
            return player;
        }
        sender.sendMessage(USAGE);
        return null;
    }

    private void showInfo(CommandSender sender, Player target) {
        HealthService health = plugin.healthService();
        HealthRules rules = health.rules();
        // 初始生命按玩家 MAX_HEALTH 属性实时计算（移除本插件修饰符后的值）。
        HealthService.HealthState state = health.apply(target);
        double deaths = state.deaths();
        // 每次死亡先按死亡前的基础生命计算掉落概率，所以预览直接用当前状态的概率。
        double chance = state.dropChance();
        // 下次死亡处理预览：额外生命足够则完全抵消；不足则消耗全部剩余额外生命并按不足比例增加死亡计数。
        HealthRules.DeathOutcome preview = rules.resolveDeath(deaths, state.extraHealth());

        sender.sendMessage(TextUtil.color("&e===== Better_Death ====="));
        sender.sendMessage(TextUtil.color("&7玩家: &f" + target.getName()));
        sender.sendMessage(TextUtil.color("&7死亡计数: &f" + TextUtil.number(deaths)));
        sender.sendMessage(TextUtil.color("&7初始生命(无额外/无扣除时): &f" + TextUtil.number(state.initialHealth())));
        sender.sendMessage(TextUtil.color("&7基础生命上限: &f" + TextUtil.number(state.baseHealth())
                + " &7(每次死亡 -" + TextUtil.number(rules.healthLossPercentage()) + "%"
                + " = -" + TextUtil.number(rules.healthLossPerDeath(state.initialHealth())) + " 点"
                + "，最低 " + TextUtil.number(rules.minHealth()) + ")"));
        sender.sendMessage(TextUtil.color("&7剩余额外生命: &f" + TextUtil.number(state.extraHealth())
                + " &7/ " + TextUtil.number(rules.extraHealthLimit())
                + " &7（抵消一次死亡需 " + TextUtil.number(rules.extraLifeDeathCost()) + " 点）"));
        sender.sendMessage(TextUtil.color("&7当前最大生命: &f" + TextUtil.number(state.maxHealth()) + " &7点"));
        sender.sendMessage(TextUtil.color("&7下次死亡掉落概率(按当前最大生命): &f" + TextUtil.percent(chance)));
        if (preview.offset()) {
            sender.sendMessage(TextUtil.color("&7下次死亡将由额外生命完全抵消：消耗 &f"
                    + TextUtil.number(rules.extraLifeDeathCost()) + " &7点额外生命，死亡计数不变。"));
        } else if (preview.deathCountIncrease() < 1.0 - 1e-9) {
            double percent = rules.healthLossPercentage() * preview.deathCountIncrease();
            double points = rules.healthLossPerDeath(state.initialHealth()) * preview.deathCountIncrease();
            sender.sendMessage(TextUtil.color("&7下次死亡额外生命不足：消耗剩余 &f"
                    + TextUtil.number(state.extraHealth()) + " &7点，死亡计数 +"
                    + TextUtil.number(preview.deathCountIncrease())
                    + " &7，生命上限扣除 &f" + TextUtil.number(percent) + "%&7 初始生命（"
                    + TextUtil.number(points) + " 点）。"));
        } else {
            sender.sendMessage(TextUtil.color("&7下次死亡时未消耗额外生命，死亡计数将 +1。"));
        }
        if (!plugin.config().dropEnabled()) {
            sender.sendMessage(TextUtil.color("&7当前 drop.enabled=false，死亡时不按概率处理掉落。"));
        }
        if (Boolean.TRUE.equals(target.getWorld().getGameRuleValue(GameRules.KEEP_INVENTORY))) {
            sender.sendMessage(TextUtil.color("&7当前世界已开启死亡不掉落，死亡时不会触发概率掉落。"));
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission(PERMISSION)) {
            return List.of();
        }
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> result = new ArrayList<>();
            for (String option : List.of("reload", "info", "reset")) {
                if (option.startsWith(prefix)) {
                    result.add(option);
                }
            }
            return result;
        }
        if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (!sub.equals("info") && !sub.equals("reset")) {
                return List.of();
            }
            String prefix = args[1].toLowerCase(Locale.ROOT);
            List<String> result = new ArrayList<>();
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (player.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) {
                    result.add(player.getName());
                }
            }
            return result;
        }
        return List.of();
    }
}
