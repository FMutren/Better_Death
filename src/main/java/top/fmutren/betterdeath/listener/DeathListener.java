package top.fmutren.betterdeath.listener;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameRules;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import top.fmutren.betterdeath.BetterDeathPlugin;
import top.fmutren.betterdeath.core.DropSelector;
import top.fmutren.betterdeath.service.HealthService;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

public final class DeathListener implements Listener {

    private final BetterDeathPlugin plugin;

    public DeathListener(BetterDeathPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player player = event.getPlayer();
        HealthService health = plugin.healthService();

        // 每次死亡先按死亡前的基础生命计算本次掉落概率，再处理额外生命抵消/不足比例和生命上限扣除。
        HealthService.HealthState beforeDeath = health.apply(player);
        double chance = beforeDeath.dropChance();
        health.handleDeath(player);

        // 开启死亡不掉落（keepInventory）时不做概率保留/掉落处理，物品按原版全部保留。
        if (event.getKeepInventory()
                || Boolean.TRUE.equals(player.getWorld().getGameRuleValue(GameRules.KEEP_INVENTORY))) {
            return;
        }

        List<ItemStack> drops = event.getDrops();
        if (drops.isEmpty()) {
            return;
        }

        // 只对确认来自玩家当前身上的掉落条目做概率/保留处理。
        // 战利品表或其他插件追加的掉落保持原样，始终留在掉落列表中。
        List<ItemStack> ownedPool = snapshotOwnedItems(player);
        List<ItemStack> playerDrops = new ArrayList<>();
        List<ItemStack> finalDrops = new ArrayList<>(drops.size());
        for (ItemStack drop : drops) {
            if (drop == null || drop.getType().isAir() || drop.getAmount() <= 0) {
                continue;
            }
            if (removeOwnedMatch(ownedPool, drop)) {
                playerDrops.add(drop);
            } else {
                finalDrops.add(drop);
            }
        }

        List<ItemStack> kept = new ArrayList<>();
        if (plugin.config().keepBindingCurseItems()) {
            Iterator<ItemStack> iterator = playerDrops.iterator();
            while (iterator.hasNext()) {
                ItemStack item = iterator.next();
                if (item.containsEnchantment(Enchantment.BINDING_CURSE)) {
                    iterator.remove();
                    kept.add(item);
                }
            }
        }

        if (plugin.config().dropEnabled() && !playerDrops.isEmpty()) {
            // 先 roll 掉落件数（期望 = 概率 * 物品件数），再随机抽取对应数量的物品下标。
            boolean[] shouldDrop = DropSelector.select(playerDrops.size(), chance, ThreadLocalRandom.current());
            for (int index = 0; index < playerDrops.size(); index++) {
                ItemStack item = playerDrops.get(index);
                if (shouldDrop[index]) {
                    finalDrops.add(item);
                } else {
                    kept.add(item);
                }
            }
        } else {
            finalDrops.addAll(playerDrops);
        }

        drops.clear();
        drops.addAll(finalDrops);

        // 使用 Paper 的 itemsToKeep 机制：把保留物品从掉落列表移出并交给服务端，
        // 玩家重生时服务端会把这些物品放回背包（无需额外持久化或延迟返还）。
        if (!kept.isEmpty()) {
            event.getItemsToKeep().addAll(kept);
        }

        notifyDroppedItems(player, drops);
    }

    /**
     * 记录事件发生时玩家身上的物品快照，用于区分玩家自身掉落与外部追加掉落。
     */
    private static List<ItemStack> snapshotOwnedItems(Player player) {
        List<ItemStack> items = new ArrayList<>();
        PlayerInventory inventory = player.getInventory();
        addOwned(items, inventory.getStorageContents());
        addOwned(items, inventory.getArmorContents());
        addOwned(items, new ItemStack[]{inventory.getItemInOffHand()});
        addOwned(items, new ItemStack[]{player.getItemOnCursor()});
        return items;
    }

    private static void addOwned(List<ItemStack> target, ItemStack[] source) {
        if (source == null) {
            return;
        }
        for (ItemStack item : source) {
            if (item != null && !item.getType().isAir() && item.getAmount() > 0) {
                target.add(item);
            }
        }
    }

    /**
     * 从玩家物品快照中消耗一个与 drop 匹配的条目。
     * 优先按对象同一匹配，其次按类型/组件与数量匹配（isSimilar 会忽略数量）。
     */
    private static boolean removeOwnedMatch(List<ItemStack> owned, ItemStack drop) {
        for (int index = 0; index < owned.size(); index++) {
            if (owned.get(index) == drop) {
                owned.remove(index);
                return true;
            }
        }
        for (int index = 0; index < owned.size(); index++) {
            ItemStack candidate = owned.get(index);
            if (candidate.getAmount() == drop.getAmount() && candidate.isSimilar(drop)) {
                owned.remove(index);
                return true;
            }
        }
        return false;
    }

    /**
     * 在聊天栏用红色提示本次死亡实际掉落了哪些物品。
     * 物品名使用 ItemStack#effectiveName()，可保留 CraftEngine/自定义显示名，
     * 原版物品发送为可翻译组件，会按客户端语言显示。
     */
    private void notifyDroppedItems(Player player, List<ItemStack> drops) {
        String template = plugin.config().droppedItemsMessage();
        if (template == null || template.isEmpty() || drops.isEmpty()) {
            return;
        }

        List<ItemStack> actual = new ArrayList<>(drops.size());
        for (ItemStack item : drops) {
            if (item != null && !item.getType().isAir() && item.getAmount() > 0) {
                actual.add(item);
            }
        }
        if (actual.isEmpty()) {
            return;
        }

        Component items = Component.empty().color(NamedTextColor.RED);
        for (int index = 0; index < actual.size(); index++) {
            if (index > 0) {
                items = items.append(Component.text("、", NamedTextColor.RED));
            }
            ItemStack item = actual.get(index);
            items = items
                    .append(item.effectiveName().color(NamedTextColor.RED))
                    .append(Component.text(" ×" + item.getAmount(), NamedTextColor.RED));
        }

        String marker = "%items%";
        int placeholder = template.indexOf(marker);
        Component message;
        if (placeholder >= 0) {
            String prefix = template.substring(0, placeholder);
            String suffix = template.substring(placeholder + marker.length());
            message = Component.text(prefix, NamedTextColor.RED)
                    .append(items)
                    .append(Component.text(suffix, NamedTextColor.RED));
        } else {
            message = Component.text(template, NamedTextColor.RED).append(items);
        }
        player.sendMessage(message);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        plugin.healthService().apply(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        plugin.healthService().apply(event.getPlayer());
    }
}
