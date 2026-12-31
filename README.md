# 光点：护盾 · Minecraft 1.21.1

《光点：护盾》（Light Point: Shields）是一款以护盾和构造体为核心的 Minecraft 战斗与冒险模组，灵感来自《新星漂移》（Nova Drift）。把护盾、机身与模块装入光点核心，组合防护、反击和构造体能力。

- 基础、光环、反射、增幅、跃传和虹吸护盾各有四阶。多件护盾可分别承伤、冷却并恢复。
- 无人机、僚机与蜂群提供出击、拦截及支援。配置模块可以改变它们的攻击方式和协同效果。
- 生物死亡可结算光点经验。提升光点等级后，用升级点从随机构建池获取新装备，也可以升级已有护盾。
- 潜行右键光点核心方块可前往孤岛。首次抵达古城北岸后，可沿悬街登上金枝古塔，穿过方块云探索上层露台。离开孤岛会回到进入前的位置。旧存档中已生成的区块会保留原貌。

TaCZ 枪械的点射复制弹会播放原枪音效。装备强袭时，按住 TaCZ 开火键即可持续击发，原始击发与复制弹都叠加强袭并结算自伤。枪械间隔缩至每刻一发后，剩余射速增益按该枪射速换算成伤害。

## 安装与开发

当前工程构建基线为 **NeoForge 21.1.233**、**Java 21**，模组版本为 **1.3.1**。联机时在客户端和服务端使用同一次构建的主模组 JAR。

Curios、FTB Quests 和 TaCZ 是主模组的可选联动。安装 [TaCZ 1.21.1 NeoForge 版](https://www.curseforge.com/minecraft/mc-mods/timeless-and-classics-zero/files/9623169) 后，枪械参与弹射物点射，按枪械实际射速和玩家攻速倍率计算冷却，冷却期间无法开火。反射护盾也能反弹 TaCZ 动能子弹。

独立的「光点远征」面向整合包，提供专用配置、配方和护盾槽规则，另需 Curios、Paraglider 与 Explorer’s Compass。

安装对应版本的 JDK 并配置好 `JAVA_HOME`，在仓库根目录执行下方命令。首次构建需要联网，Gradle 会自动获取 Curios、TaCZ 和 JEI API。Linux 和 macOS 下将 `.\gradlew.bat` 换成 `./gradlew`。

```powershell
.\gradlew.bat build observerJar expeditionJar mechanicsRegression
```

启动开发客户端用 `.\gradlew.bat runClient`，启动开发服务端用 `.\gradlew.bat runServer`。主模组、可选 Observer 和光点远征的 JAR 位于 `build/libs/`。

在开发环境测试 TaCZ 联动时，给启动命令加上 `-PtaczDev=true`。

## 独立便携炮台

将 `build/libs/portable-turret-1.0.4.jar` 放入 Minecraft 1.21.1、NeoForge 21.1.233 实例的 `mods` 目录即可使用。联机时客户端和服务端都需要安装。便携炮台包装和三个模块都有生存配方。

右键方块部署炮台，手持空包装右键炮台收回。三种模块可以共存，每种只需安装一次。炮台的当前生命、模块和永久强化都会随包装保存。

| 右键炮台时持有 | 效果 |
| --- | --- |
| 战争机器模块 | 攻速和转向各 +30%，每次装填发射 15 对追踪导弹 |
| 据点防守模块 | 炮台最大生命 +50% |
| 炮火反制模块 | 保留来袭弹射物拦截及生命、伤害、攻速、转向各 +10% |
| 红石块 | 每消耗 1 块，基础子弹和导弹伤害各 +0.03 |
| 铜块 | 每消耗 1 块，炮台最大生命 +1 |
| 下界之星 | 每台消耗 1 颗，永久每秒恢复炮台最大生命的 2% |

炮台免疫归属玩家造成的伤害，在拥有者存活且处于同维度时开火，攻击范围为 40 格。红石块和铜块可反复使用，达到原版属性上限后不再扣除材料。

`gradlew.bat portableTurretJar` 构建独立 JAR，`gradlew.bat runPortableTurretClient` 启动独立开发客户端，`gradlew.bat runPortableTurretGameTest` 用成品 JAR 运行回归。

## 默认玩法

三版主模组默认值一致，通用配置位于 `config/gytrinket/gytrinket-common.toml`。开发实例使用 `run/config/gytrinket/` 下的同名文件。

| 配置项 | 默认值 | 效果 |
| --- | --- | --- |
| `first_run.enabled` | `true` | 首次进入游戏按 H 只显示游玩模式选择（升级点构建池 / 合成轻度 / 合成重度 / 构建池与合成），选择后写入对应配置并关闭此项；启用代币模式时忽略 |
| `random_build.enabled` | `true` | 玩家面板启用随机构建池 |
| `random_build.tokenEnabled` | `false` | 使用升级点兑换物品 |
| `random_build.upgradePointsMultiplier` | `8` | 每件物品消耗 8 点升级点 |
| `crafting_disable.disableCraftingMode` | `1` | 禁用本模组带属性或特殊机制物品的常规合成，升级功能可用 |
| `crafting_disable.expensiveRecipes` | `false` | 物品合成模式（重度/混合）使用的昂贵版本配方：用独立的新配方替换普通配方 |
| `equipment.curiosShieldSlotOnly` | `false` | 护盾可装在光点核心，主模组默认无需专用 Curios 护盾槽 |

## 工程结构

- `src/main` 包含主模组源码和运行资源，`src/observer` 与 `src/expedition` 分别构建调试工具和光点远征。
- `src/mechanicsTest` 和 `src/gameTest` 分别用于机制回归和游戏内测试。
- `src/portableTurret` 和 `src/portableTurretTest` 是独立便携炮台及其测试。`check` 还会编译 `tools/preview` 中的地形预览源码。
- 在仓库根目录运行 Gradle Wrapper。生成的 JAR 位于 `build/libs/`，开发实例位于 `run/`。
