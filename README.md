# Better_Death

面向 **Paper + CraftEngine** 的死亡惩罚插件：死亡时优先使用额外生命抵消死亡计数，不足时按不足比例扣除基础生命；饱食度（饱和度）达到 20 时恢复一次死亡计数，且不扣减饥饿值；使用 CraftEngine 或原版物品获得可消耗的额外生命；死亡时按比例概率保留/掉落物品。

前置插件为 CraftEngine（`depend: [CraftEngine]`）。插件使用了 Paper 提供的 `PlayerDeathEvent#getItemsToKeep()`，不适用于纯 Spigot 或过旧的 Paper API。

## 功能与规则

> 生命值单位：**1 颗心 = 2 点生命**。原版初始生命为 20 点（10 颗心）。

### 1. 死亡扣除与额外生命抵消

- 玩家每次实际死亡时：
  - 若当前**剩余额外生命 >= `extra_life_death_cost`**（默认 2 点），优先消耗该点数，**本次死亡计数不增加**（完全抵消一次死亡计数）；
  - 若剩余额外生命不足：**消耗全部剩余额外生命**，并按不足比例增加死亡计数：
    `不足比例 = (extra_life_death_cost - 剩余额外生命) / extra_life_death_cost`；
    基础生命只按 `不足比例 × health_loss_percentage` 扣除（相对于初始生命）。
- **死亡计数支持小数**。例如需要 2 点但只有 1 点时：消耗这 1 点额外生命，死亡计数 +0.5，基础生命只扣除默认 10% 的一半（5%）。没有额外生命时不足比例为 100%，死亡计数 +1，正常扣除完整百分比。
- 已经被消耗的额外生命不会因为重生或降低死亡计数而自动恢复，必须重新使用道具补充。
- 死亡计数和剩余额外生命都保存在玩家的 PersistentDataContainer 中，重启服务器不会丢失。
- 公式：

```text
初始生命(player)
  = 玩家在没有额外生命、也没有任何死亡扣除时的最大生命

每次死亡扣除点数
  = 初始生命 * health_loss_percentage / 100

基础生命（死亡计数扣除后的生命上限，不含额外生命）
  = max(min_health, 初始生命 - 死亡计数 * 每次死亡扣除点数)

额外生命
  = min(剩余额外生命, extra_health_limit)

当前最大生命
  = 基础生命 + 额外生命

掉落概率
  = clamp(1 - 当前最大生命 / 初始生命, 0, 1)
```

- **初始生命动态获取**：插件每次计算时先移除自己添加的临时属性修饰符，再读取玩家当前的 `Attribute.MAX_HEALTH`，得到的“无额外生命、无死亡扣除时的生命上限”就是该玩家的初始生命。原版玩家为 20；其他插件通过基础值或属性修饰符调整过的生命上限也会被纳入。
- 每次死亡扣除初始生命的 `health_loss_percentage`（默认 10%），该值既是百分比扣除的基数，也是掉落概率的分母。
- **额外生命不计入初始生命和基础生命计算**，但会计入当前最大生命，并被死亡消耗。掉落概率的“剩余生命”使用当前最大生命（包含剩余额外生命），因此额外生命会降低掉落概率。
- 以原版初始生命 20、默认每次死亡 -10% = -2 点、最低 6 为例，基础生命为：

```text
死亡计数： 0   1   2   3   4   5   6   7+
基础生命：20  18  16  14  12  10   8   6
```

- 额外生命会按照`extra_life_death_cost`抵扣死亡计数（默认2）：若拥有 4 点额外生命、当前死亡计数为 0，则：

```text
第 1 次死亡：额外生命 4 -> 2，抵消本次死亡计数，死亡计数仍为 0，当前最大生命 20 + 2 = 22
第 2 次死亡：额外生命 2 -> 0，抵消本次死亡计数，死亡计数仍为 0，当前最大生命 20 + 0 = 20
第 3 次死亡：额外生命不足 2 点，无法抵消，死亡计数变为 1，基础生命 18，当前最大生命 18
之后饱食度（饱和度）达到 20 使死亡计数 1 -> 0：基础生命回到 20，但额外生命仍为 0，需要重新使用道具
```

- 若剩余额外生命不足 `extra_life_death_cost`（例如目前有 1 点而需要 2 点），这 1 点会被全部消耗，死亡计数增加 0.5（不足比例 50%），基础生命只扣除 5% 初始生命（默认百分比 10% × 50%）。之后需要重新使用道具才能获得额外生命。

### 2. 饱食度（饱和度）达到 20 恢复死亡计数

- 插件每 tick 检查在线玩家；当 `Player#getSaturation()`（饱食度/饱和度）达到 20 且当前死亡计数大于 0 时：
  - 死亡计数 -1（不会低于 0），并重新计算基础生命；
  - 清空饱食度（饱和度）与消耗度；
  - **不修改饥饿值**（食物条保持原值）；
  - 在聊天栏发送 `food.message`，默认是 `&6充盈的食物让你感到精力充沛。`
- 直接按饱食度数值判断，不再依赖 `FoodLevelChangeEvent`，也不需要等到饥饿值从不足 20 升到 20；饱食度达到 20 后的下一 tick 即会触发。
- 降低死亡计数只会提高基础生命，**不会恢复已经消耗的额外生命**。
- 死亡计数为 0 时不会触发，也不会清空饱食度。

### 3. 使用物品增加额外生命（CraftEngine 优先，原版回退）

在 `config.yml` 中配置，**仅支持列表写法**：

```yaml
increase_heart_item:
  - "better_death:living_crystal": 2   # 配套资源包生命水晶：增加 2 点
# 需要其他物品时按相同格式追加；空配置写 increase_heart_item: []
```

- 每个列表项是一个 `"物品ID": 增加的生命值` 映射；值为正整数（增加的生命值点数，2 点 = 1 颗心）。
- 支持 CraftEngine 物品 ID 和原版物品 ID。解析顺序：先按 CraftEngine 查找；CE 找不到时再按原版物品匹配（完整 `minecraft:xxx`，或配置 ID 冒号后的物品名，例如 `myitems:diamond` 会回退为原版钻石）。CE 和原版都找不到时会在控制台提示“未找到 CraftEngine 物品 …”并跳过该配置项。
- 运行时优先按 CE 物品 ID 匹配；CE 物品未命中时按其底层原版材质 ID 回退；非 CE 原版物品直接按材质 ID 匹配。
- CraftEngine 默认延迟加载配置；插件会等待 CE 初始加载完成（或 `/ce reload`）后自动校验并更新生效列表。修改本插件配置后执行 `/betterdeath reload`；修改 CE 物品后执行 `/ce reload` 即可触发重新校验。
- 玩家**主手右键**使用生效列表中的物品时：
  - 立即生效，消耗 1 个物品（创造模式同样按此处理）；
  - 增加剩余额外生命，但累计剩余额外生命不会超过 `extra_health_limit`（默认 6 点）；
  - 已达到额外生命上限时拦截使用、不消耗物品，并发送 `messages.heart_item_at_limit`。
- 使用道具只按配置数值增加剩余额外生命（例如 living_crystal 为 2 点），从而提高当前最大生命；**不会修改死亡计数**，即使当前死亡计数大于 1 也不会变成 -1。
- 额外生命会计入当前最大生命，并在死亡时优先消耗以抵消死亡计数。被消耗后不会由重生或饱食度恢复，需要再次使用道具；此时消息中的 `%amount%` 显示本次当前最大生命的实际增加量。
- 配置项 `increase_heart_item` 为空列表时该功能不生效。
- 被本插件匹配后，会取消这次右键的原版使用（不会吃掉/放置）。但 CraftEngine 或其他插件的物品监听器可能先于本插件执行，本插件无法撤销它们已经触发的效果；请为生命物品使用没有其他右键行为/食用效果的专用物品。副手使用暂不处理。

### 4. 死亡时按概率保留物品

死亡时先计算本次掉落概率，再处理本次死亡：

```text
当前最大生命 = 基础生命 + 剩余额外生命
掉落概率 p = clamp(1 - 当前最大生命 / 初始生命, 0, 1)
```

- **额外生命不计入基础生命和初始生命，但会计入当前最大生命**，因此会降低掉落概率。以原版初始生命 20、默认每次死亡 -10% 为例，无额外生命时按本次死亡前的死亡计数计算：

```text
本次死亡前死亡计数： 0    1    2    3    4    5    6    7+
基础生命： 20   18   16   14   12   10    8    6
无额外生命时概率： 0%  10%  20%  30%  40%  50%  60%  70%
```

- 有额外生命时，概率分子使用当前最大生命（基础生命 + 剩余额外生命）。例如初始生命 20、本次死亡前死亡计数 2（基础生命 16）、剩余额外生命 2：当前最大生命 18，掉落概率为 `1 - 18/20 = 10%`；没有额外生命时则为 20%。
- 本次掉落概率按死亡前的当前最大生命计算，与这次死亡之后消耗额外生命或增加死亡计数无关；这些后续变化只影响之后的死亡。
- **只处理玩家自身的物品**：在死亡事件中会读取玩家背包（主物品栏、盔甲、副手、光标）的快照，只有能匹配到快照的 `getDrops()` 条目才参与概率/保留处理。战利品表或其他插件追加的掉落不参与概率，保持原样始终掉落。
- 开启死亡不掉落时（`PlayerDeathEvent#getKeepInventory()` 为 true，或世界的 `keepInventory` 游戏规则开启），完全跳过本插件的掉落处理，物品按原版全部保留。
- `drop.enabled: false` 时不按概率处理，玩家物品按原版规则全部掉落（绑定诅咒保留配置与掉落提示仍然生效）。
- `drop.keep_binding_curse_items`（默认 `false`）：开启后，玩家自身物品中带有**绑定诅咒**（`binding_curse`）附魔的物品在死亡时必定保留、不参与概率判定。处理顺序是先把这些物品从掉落列表移入 `itemsToKeep`，再对其余物品按概率计算；即使 `drop.enabled: false`，绑定诅咒物品仍会被保留。
- 实际掉落物品时会在玩家聊天栏发送一条**红色**提示，列出掉落物品及数量，配置项为 `messages.dropped_items`（默认 `你掉落了：%items%`）。物品名使用 `ItemStack#effectiveName()`：CraftEngine 自定义物品显示其自定义名称，原版物品按客户端语言本地化显示；多项用“、”分隔。消息主体为红色，物品名自身的自定义颜色/子组件样式可能保留。开启死亡不掉落或没有物品掉落时不发送。
- 掉落算法（先 roll 掉落件数，再随机抽取点位，减少随机计算量）：
  1. 设完成绑定诅咒剔除后、玩家自身待掉落物品条目数为 `N`，先令 `E = p * N`（外部追加掉落不计入 `N`）；
  2. 掉落件数 `k = floor(E)`，再以概率 `frac(E)` 额外 +1，因此 `E[k] = p * N` 精确成立；
  3. 在 `N` 个物品下标中用部分 Fisher-Yates 不放回随机抽取 `k` 个下标，这些物品掉落，其余物品保留；
  4. 每个物品的边际掉落概率 = `E[k] / N = p`，随机调用次数由逐件判断的 N 次减少为至多 1 + k 次。
- 说明：这是**不放回抽样**，同一场死亡中各物品是否掉落不再是相互独立的；总掉落件数期望与每件物品的边际概率均符合要求。
- `N` 按玩家自身待掉落的 `ItemStack` 条目计（一个堆叠算一件；包含背包、盔甲与副手）。
- 没有命中的物品会从 `getDrops()` 移出并加入 Paper 的 `PlayerDeathEvent#getItemsToKeep()`，由服务端在玩家重生时放回背包（无需额外的延迟任务或自定义持久化文件）。
- 该机制同样适用于玩家在死亡界面断线后重新进入的情况；保留物品不会出现在世界里被其他玩家捡走。

## 配置

首次启动会在 `plugins/Better_Death/config.yml` 生成默认配置。默认已启用配套资源包中的生命水晶 `better_death:living_crystal`（每个增加 2 点额外生命），可按相同列表格式追加其他物品。示例：

```yaml
health_loss_percentage: 10.0      # 每次死亡扣除初始生命的百分比
min_health: 6.0                   # 基础生命最低值（必须 >= 1）
extra_health_limit: 6.0           # 剩余额外生命上限
extra_life_death_cost: 2.0        # 完全抵消一次死亡计数所需点数（不足时按不足比例）

increase_heart_item:
  - "better_death:living_crystal": 2   # 配套资源包生命水晶：增加 2 点

food:
  message: "&6充盈的食物让你感到精力充沛。"

drop:
  enabled: true
  keep_binding_curse_items: false   # 绑定诅咒物品不掉落（默认关）

messages:
  dropped_items: "你掉落了：%items%"   # 消息主体红色，%items% 为掉落物列表
  heart_item_used: "&a生命上限提升了 %amount% 点，当前上限：%max_health% 点（额外 %extra_health%/%extra_limit% 点）。"
  heart_item_at_limit: "&e额外生命已达到上限（%extra_limit% 点），无法继续提升。"
```

- 生命值单位均为“点”，1 颗心 = 2 点；在原版初始生命 20 时，默认每次死亡扣除 10% 即 2 点（1 颗心）。初始生命按每个玩家的实际最大生命实时计算，不再读取 `initial_health` 配置。
- `health_loss_percentage` 取值范围为 0~100，超过 100 会被收窄并输出警告。
- 旧配置项 `health_loss_per_death`（固定点数）已不再使用，也不会自动换算；请改用 `health_loss_percentage`（百分比）。如果配置里仍保留 `initial_health`，它会被忽略并在控制台提示。
- `min_health` 是基础生命的绝对最低值（必须 >= 1）；由于初始生命按玩家动态读取，不再有 `min_health <= initial_health` 的配置限制。
- `extra_life_death_cost` 必须大于 0；剩余额外生命足够时完全抵消本次死亡计数，不足时消耗全部剩余额外生命，死亡计数增加 `不足比例 = (extra_life_death_cost - 剩余额外生命) / extra_life_death_cost`，生命上限按该比例乘 `health_loss_percentage` 扣除。死亡计数因此可能是小数（例如 0.5）。
- `increase_heart_item` 只支持列表写法；支持 CraftEngine 与原版物品 ID，CE 找不到时会按原版物品匹配，CE 和原版都找不到的项会在控制台提示并跳过。
- `drop.keep_binding_curse_items` 默认为 `false`（关闭）；开启后玩家自身的绑定诅咒物品不参与概率掉落。需要配合 Paper 的 `getItemsToKeep()` 机制。
- 除 `messages.dropped_items` 外，其余玩家消息支持 `&` 颜色代码；将消息留空则不发送。
- `messages.dropped_items` 的消息主体为红色，`%items%` 会替换为“物品名 × 数量”的列表（多项用“、”分隔）；不需要写颜色代码，留空则不发送。
- `heart_item_used` 可用占位符：`%amount%`（本次当前最大生命实际增加量，受额外生命上限限制）、`%max_health%`（当前最大生命）、`%extra_health%`（当前剩余额外生命）、`%extra_limit%`（额外生命上限）。

## 命令与权限

| 命令 | 说明 |
| --- | --- |
| `/betterdeath reload` | 重载 `config.yml`，并按新配置刷新所有在线玩家 |
| `/betterdeath info [玩家]` | 查看死亡计数、剩余额外生命、基础生命、当前最大生命、下次死亡处理与掉落概率 |
| `/betterdeath reset <玩家>` | 将该在线玩家的死亡计数和额外生命清零 |

- 别名：`/bd`
- 权限：`betterdeath.admin`（默认 OP）
- 为了让管理命令能重置目标，`info` / `reset` 的目标玩家必须在当前在线。
- `info` 显示的下次死亡掉落概率按当前（死亡前）最大生命计算，包含剩余额外生命；处理预览仍会显示下次死亡是完全抵消、部分抵消还是死亡计数 +1。死亡计数可能显示为小数。

## 安装

1. 确保服务器已安装 **CraftEngine**（本项目通过 `depend: [CraftEngine]` 加载）。
2. 把 `build/libs/Better_Death-1.0.0.jar` 放入服务器的 `plugins/`。
3. 把本仓库的 `better_death/` 整个文件夹复制到服务器的 `plugins/CraftEngine/resources/`（该文件夹包含 `pack.yml`、`configuration/` 和 `resourcepack/`）。
4. 重启服务器，或执行 `/ce reload` 并按 CraftEngine 的资源包流程重新加载；首次加载插件会生成 `plugins/Better_Death/config.yml`。
5. 按需编辑配置后执行 `/betterdeath reload`。

## 随附的 CraftEngine 资源包（better_death）

仓库根目录的 `better_death/` 是与本插件配套的 CraftEngine 资源包：

- 自定义物品 `better_death:living_crystal`（生命水晶），贴图位于 `resourcepack/assets/better_death/textures/living_crystal.png`；插件默认配置已将该物品设为额外生命物品（每个增加 2 点）；
- 默认配方：8 个钻石（A）围住 1 个下界之星（B），合成 1 个生命水晶；
- 战利品表 `better_death:living_crystal_extra_drop`，默认随机概率 1%，并作为 `better_death:living_crystal_container` 和 `better_death:living_crystal_vault` 两个掉落来源的奖励；
- 物品配置中的贴图路径为 `better_death:living_crystal`，与 `resourcepack/` 下的贴图位置对应。

文件夹结构遵循 CraftEngine 约定：`configuration/` 放物品、配方和战利品配置，`resourcepack/` 放客户端资源。将 `better_death/` 放进 `plugins/CraftEngine/resources/` 后，CE 重载即可识别。

## 构建与测试

本机环境：JDK 25，PowerShell。

```powershell
cd Better_Death
.\build.ps1    # 编译并打包到 build/libs/Better_Death-1.0.0.jar
.\test.ps1     # 先构建，再运行不依赖服务端的公式/抽样自测
```

- `build.ps1` 直接调用 `javac --release 25`，编译依赖取自 `libs/`；最终 jar 只包含本插件类和资源，不内置 Paper/CraftEngine 的依赖。
- `test.ps1` 会验证：不同初始生命下的百分比扣除与基础生命、额外生命完全抵消、不足比例的部分抵消与不恢复、额外生命计入当前最大生命和掉落概率、抵消消耗可配置、额外生命上限与截断、自定义参数、抽样边界，以及 30 万次模拟下“期望掉落件数 = 概率 × 物品数量”和每件物品边际概率。

## 目录结构

```text
Better_Death/
├─ build.ps1 / test.ps1
├─ better_death/             配套 CraftEngine 资源包（pack.yml、configuration、resourcepack）
├─ libs/                     编译期依赖（Leaf API、CraftEngine 等）
├─ src/main/java/top/fmutren/betterdeath/
│  ├─ BetterDeathPlugin.java
│  ├─ TextUtil.java
│  ├─ config/PluginConfig.java
│  ├─ core/HealthRules.java      纯生命/概率公式
│  ├─ core/DropSelector.java     先 roll 件数再随机选点的抽样
│  ├─ service/HealthService.java
│  ├─ listener/CraftEngineListener.java
│  ├─ listener/DeathListener.java
│  ├─ listener/FoodListener.java
│  ├─ listener/ItemUseListener.java
│  └─ command/BetterDeathCommand.java
├─ src/main/resources/
│  ├─ plugin.yml
│  └─ config.yml
├─ tools/HealthRulesTest.java
└─ build/libs/Better_Death-1.0.0.jar
```

## 注意事项 / 已知限制

1. **最大生命属性与初始生命**：插件不再把计算结果写入 `MAX_HEALTH` 的永久基础值，而是添加一个临时（transient）`MULTIPLY_SCALAR_1` 属性修饰符（key：`betterdeath:health_adjustment`），把实际最大生命缩放到公式值。每次计算时先移除该修饰符，再读取 `MAX_HEALTH` 值，这就是玩家“无额外生命、无死亡扣除”的初始生命，因此其他插件提供的基础生命/属性修饰符会计入初始生命。插件禁用时会移除自己的修饰符；若目标值超出服务器属性上限，实际最大生命会被服务端裁剪。
2. **额外生命参与死亡抵消**：`当前最大生命 = 基础生命 + 剩余额外生命`；死亡时若额外生命足够支付 `extra_life_death_cost`，会优先扣除并完全抵消死亡计数；不足时消耗全部剩余额外生命，死亡计数按不足比例增加（可为小数），基础生命按 `不足比例 × health_loss_percentage` 扣除。已经消耗的额外生命不会由重生或饱食度恢复，只能重新使用道具；额外生命不计入基础生命和初始生命计算，但会计入当前最大生命，因此会降低掉落概率。
3. **外部掉落的识别**：只会对能匹配到玩家背包/盔甲/副手/光标快照的 `getDrops()` 条目应用概率与保留逻辑；其他插件追加的掉落保持原样。若其他插件在死亡事件中先修改了玩家背包或掉落列表，可能导致部分条目被当作外部掉落而不参与概率；反之，与玩家物品完全相同的外部掉落可能被当作玩家物品。概率结果受此影响时以实际游戏行为为准。
4. **CraftEngine 物品交互**：CE 的物品监听器可能早于本插件执行右键行为；本插件只能取消尚未执行的原版使用，无法撤销 CE 或其他插件已经产生的效果。请使用没有其他右键行为/食用效果的专用生命物品。
5. **物品识别**：生命物品优先匹配 CraftEngine 物品；CE 找不到配置 ID 时按原版物品 ID/材质回退匹配（支持完整 `minecraft:xxx` 及冒号后的物品名），CE 和原版都找不到时在控制台提示并跳过。插件监听 `CraftEngineReloadEvent`，在 CE 初始加载完成和 `/ce reload` 后自动校验配置；若 CE 加载异常或没有收到重载事件，可执行 `/ce reload` 或 `/betterdeath reload` 触发校验。建议使用 CE 常规的小写 `namespace:id` 格式配置。
6. **保留物品依赖 Paper API**：使用 `PlayerDeathEvent#getItemsToKeep()` 交还保留物品；这是 Paper 提供的接口，不适用于纯 Spigot 服务端或过旧 API。
