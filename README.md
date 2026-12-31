# 光点：护盾 · Minecraft 1.19.2

《光点：护盾》（Light Point: Shields）是一款以护盾和构造体为核心的 Minecraft 战斗与冒险模组，灵感来自《新星漂移》（Nova Drift）。把护盾、机身与模块装入光点核心，组合防护、反击和构造体能力。

- 基础、光环、反射、增幅、跃传和虹吸护盾各有四阶。多件护盾可分别承伤、冷却并恢复。
- 无人机、僚机与蜂群提供出击、拦截及支援。配置模块可以改变它们的攻击方式和协同效果。
- 生物死亡可结算光点经验。提升光点等级后，用升级点从随机构建池获取新装备，也可以升级已有护盾。
- 对光点核心方块潜行右键可前往孤岛，探索城镇与陨石地带。离开孤岛会回到进入前的位置。

TaCZ 枪械的点射复制弹会播放原枪音效。装备强袭时，按住 TaCZ 开火键即可持续击发，原始击发与复制弹都叠加强袭并结算自伤。枪械间隔缩至每刻一发后，剩余射速增益按该枪射速换算成伤害。

## 安装与开发

当前工程构建基线为 **Forge 43.2.0**、**Java 17**，模组版本为 **1.0.8**。联机时在客户端和服务端使用同一次构建的主模组 JAR。

Curios、FTB Quests 和 TaCZ 是主模组的可选联动。独立的「光点远征」面向整合包，提供专用配置、配方和护盾槽规则，另需 Curios、Paraglider 与 Explorer’s Compass。

安装对应版本的 JDK 并配置好 `JAVA_HOME`，在仓库根目录执行下方命令。首次构建需要联网，Gradle 会自动获取 Curios、TaCZ 和 JEI API。Linux 和 macOS 下将 `.\gradlew.bat` 换成 `./gradlew`。

```powershell
.\gradlew.bat build observerJar expeditionJar mechanicsRegression engineTest
```

启动开发客户端用 `.\gradlew.bat runClient`，启动开发服务端用 `.\gradlew.bat runServer`。主模组、可选 Observer 和光点远征的 JAR 位于 `build/libs/`。

## 默认玩法

三版主模组默认值一致，通用配置位于 `config/gytrinket/gytrinket-common.toml`。开发实例使用 `run/config/gytrinket/` 下的同名文件。

| 配置项 | 默认值 | 效果 |
| --- | --- | --- |
| `random_build.enabled` | `true` | 玩家面板启用随机构建池 |
| `random_build.tokenEnabled` | `false` | 使用升级点兑换物品 |
| `random_build.upgradePointsMultiplier` | `8` | 每件物品消耗 8 点升级点 |
| `crafting_disable.disableCraftingMode` | `1` | 禁用本模组带属性或特殊机制物品的常规合成，升级功能可用 |
| `equipment.curiosShieldSlotOnly` | `false` | 护盾可装在光点核心，主模组默认无需专用 Curios 护盾槽 |

## 工程结构

- `src/main` 包含主模组源码和运行资源，`src/observer` 与 `src/expedition` 分别构建调试工具和光点远征。
- `src/mechanicsTest` 和 `src/gameTest` 分别用于机制回归和游戏内测试。
- `src/engineTest` 包含独立的 Java 引擎测试。
- 在仓库根目录运行 Gradle Wrapper。生成的 JAR 位于 `build/libs/`，开发实例位于 `run/`。
