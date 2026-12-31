# 金枝古城生成工具

在项目根目录执行。Node 脚本仅用内置模块。客户端和服务器直接读已打包的缓存，无需安装 Node。

```powershell
node src/tools/golden_island/build.js
node src/tools/golden_island/build.js --check
node src/tools/golden_island/audit_occupancy.js --routes
node src/tools/golden_island/material_pixels.js
.\gradlew.bat --offline mechanicsRegression jar
```

## 生成顺序与尺度

生成器使用世界坐标。下表的 Y 坐标都指铺地所在格，玩家脚底通常高一格。北岸首次落点是 (−8.5, 46, −158.5)，偏航 −5°，俯仰 −18.5°。再次进入沿用上一次离开的位置和朝向。塔心位于 (−76, 2)，塔基正门层 Y32，北面高门层 Y72，最高尖顶 (−68, 258, 18)。主梯经过七层塔厅，到达 Y172 的残拱平台。平台南面的尖塔还可登上 Y192、Y212、Y232 三处露台。

| 区域 | 生成模块 | 连接与净空 |
| --- | --- | --- |
| 下城 | [河谷地形](valley.js)、[街屋](town.js)、[连廊与树池](alleyways.js) | 街屋的门和楼梯要能通往街巷。铺设主路后再放跨巷构件。 |
| 北岸悬街 | [书商行会](annex.js)、[悬街与书室](fragments.js) | 自 Z−86 沿 X15 上行，到 Z−64 向西。两处悬街桥面为 Y64 和 Y60，桥下分别保留一层和两层书室。 |
| 塔区 | [塔身](tower.js)、[塔基](tower_base.js)、[门廊](tower_portals.js)、[塔厅](tower_halls.js)、[塔冠](tower_crown.js)、[金树](tower_tree.js) | 从 X−76 折向南，升到 Y72 进入高门。门廊先刻拱洞，最后放窗棂和玻璃。Y32 的街道另有下门。 |
| 山城 | [外城](ramparts.js)、[高桥与坡顶厅室](skyline.js) | 两座高桥从 Y112 回廊接向东西岸。东岸主阶从 (32, 84, −31) 升到 (183, 168, −31)，另有九跨斜廊。 |
| 桥下旧街 | [谷底四栋街屋](basin.js) | 从 (−3, 32, −3) 沿北向台阶下到 Y21。桥脚和房基避开古树根系。 |
| 凝云 | [低云与云面](clouds.js)、[高云](high_clouds.js) | 先保留房间、门口和街道净空，再合并云团、填补封闭气泡、区分受光面与背阴面。五种方块均有实体碰撞并透过天光。 |

## 材质与照明

- [像素稿](material_pixels.js)使用 16 × 16 色板，三种琥珀窗反光、窗沿、星芒拱顶、鎏金灯及其底盖、四张云纹共 11 张 PNG。灯芯为三帧纵向贴图。脚本默认比对资源，修改色板后带 `--write` 可重新生成。需要带 `node:zlib.crc32` 的 Node，开发环境使用 Node 24。
- [窗型与方向](glazing.js)显式写入玻璃板的连接状态。琥珀窗亮度为 12，星芒窗为 14，鎏金灯为 15。缓存打包时对所有灯块的四个水平邻格检查玻璃，包含跨区块的窗与隐形光源。
- [凝云方块](../../main/java/com/gytrinket/gytrinket/blocks/CloudBlock.java)在不同颜色相接处也剔除内部面。高云和低云有不同的色调，模型的顶面、侧面、底面分别读取染色索引 0、1、2。薄霭只放在邻近云块少的受光边缘。
- [云团编号](../../main/java/com/gytrinket/gytrinket/client/world/CloudTopology.java)按六个面连通，颜色和区块边界不参与分组。加入或移除云块时更新受影响区块，重新合并各区段边界。只在角或边上接触的云分属两团。全岛载入时有 44 个连通分量。
- [云团索引](../../main/java/com/gytrinket/gytrinket/client/world/CloudVisibility.java)将已加载的云压成 16³ 区段、4³ 粗格与混合格的体素记录。[片元测试](../../main/resources/assets/gytrinket/shaders/include/cloud_visibility.glsl)只对凝云纹理生效。从云面朝相机检查同一编号，先遇到本团云才跳过该片元。无需预先向全景深度写入云体。隔开的云团、玻璃板与水面都保留自己的半透明绘制。装有几何或细分阶段的特殊水面程序会保留光影包本身的渲染。
- [光源材质](../../main/java/com/gytrinket/gytrinket/blocks/ShaderLightMaterials.java)按当前光影包的原版灯具材质补齐模组发光方块的状态，保留包作者已有的映射。光点核心和蓝龙信标有方块实体动画，光影启用且匹配成功时，在其模型内部增加供体素光照识别的网格。五种云块的补光不加入光源映射。

## 验证

[生成入口](build.js) 对落点上方、连桥、坡道及吊灯承重位置做检查。[寻路检查](routes.js) 从北岸搜索邻接的可站格，检查 89 栋街屋的门口和上层出口、三处悬空书室、七层塔厅、残拱平台、三处尖塔露台及 4,379 格高街通路。22 处山城坡顶厅室由高街模块另外布置。寻路允许跨越一格，半砖和楼梯近似整格。另逐级验证主塔及引桥 900 格、悬街 428 格、山城 1,802 格、谷底下行梯中间三列 33 格的楼梯朝向。

[空间审查](audit_occupancy.js)与生成器共用[放置顺序](layout.js)，跟踪末次写入的建筑，核对 89 栋街屋、60 处登记空间、937 列临街窗与 19 个外城拱廊区。对照原始屋形查成片侵入和缺损，另查整层封门、跨层遮窗、树干穿室、外廊楼梯及云块挤占。保留檐口、栏杆等局部相接。

[Java 回归](../../mechanicsTest/java/com/gytrinket/gytrinket/core/world/GoldenIslandRegression.java) 通过正式解码器核对铺地、两向窗板、灯下净空、低门、五种云块、尖顶与半径 270 的地形边界。逐格比对全岛云团索引，另测跨区段连接、拆分、斜角接触和稀疏棋盘格。实机另查玩家碰撞、拱下通行、跨区块视野和外部光影。

## 渲染与存档

[维度效果](../../main/java/com/gytrinket/gytrinket/client/world/IslandDimensionEffects.java) 接管原版云层。星带、日食、极光与镜海由天空着色器按相机视线绘制，建筑和方块云可以遮住日食。精美和极佳画质下，`AFTER_CUTOUT_BLOCKS` 绘制天空和地形受光，`AFTER_TRANSLUCENT_BLOCKS` 读取包含半透明地形的深度，只给靠近日食的可见轮廓补一层暖色，保留原有透明度。Oculus 在 `RenderLevelLastEvent` 读取场景深度并补画天空。孤岛维度的固定光照角采用 1900 刻，独立于世界存档时间。复核时打开原版云开关，确认天空中只出现一处日食，所有近景云团都由方块组成。

- 运行时使用 [TownTemplatePlacer.java](../../main/java/com/gytrinket/gytrinket/core/world/TownTemplatePlacer.java) 解码 [golden_island.bin](../../main/resources/data/gytrinket/structure/golden_island.bin)。缓存经 gzip 压缩，以 GIS2 开头，使用大端序。36 × 36 个区块按 Z、X 递增。每块先存 256 字节地表高程（Y + 64，255 沿用外部地形），再存数量和 32 位方块记录。高 9 位为 Y + 64，随后各 4 位是区块内 Z 和 X，低 15 位为方块状态编号。显式建筑高度上限 Y319，最低 Y−63，基岩占据 Y−64。高程表保留原有 8 位，普通地表最高 Y190。Java 解码 Y 坐标时必须无符号右移 23 位，避免 Y192 及以上的符号位错误。
- 修改生成器后同步更新缓存。验证使用新世界，以免旧版已生成区块与新版交界。旧区块不会被新版主动清空或重建。

### Forge 1.19.2

古城模板的 181 种状态直接由本版本解析，坐标与 1.20.1 一致。外围蓝龙巢穴由 1.19.2 的结构集生成，候选点距离原点至少 400 格。其旧模板仅将氧化铜格栅、氧化雕纹铜块、未点亮的氧化铜灯分别换成青色染色玻璃、氧化切制铜块和氧化铜块。孤岛生成器只选择 `gytrinket:glaucus_lair` 结构集。

1.19.2 原版天光引擎在区段交界处可能给实心墙体留下非零天光。[服务端复核](../../main/java/com/gytrinket/gytrinket/core/world/IslandSkyLightRepair.java)只在含有古城模板的区块载入后运行一次。待区块与照明就绪，仅将仍匹配原始状态、遮光值为 15 且有天光的方块交给原版重新计算。新旧存档沿用同一路径，不重铺建筑，不主动加载邻区块，替代天光引擎自行管理照明。

1.19.2 的可选渲染路径使用 Rubidium 0.6.2c 和 Oculus 1.6.9a。通用光源映射只读取加载器当前的原版材质编号。仓库已有的 Java 17 环境和测试命令见[维护说明](../../../docs/维护说明.md)。

## 天空和地平线

用 [horizon.js](horizon.js) 生成[地平线纹理](../../main/resources/assets/gytrinket/textures/environment/island_horizon.png)。纹理横向按方位角环绕，纵向由海面朝上。RGB 依次编码远近、受光和金色装饰，按覆盖度预乘。最后一行的首个透明度值控制门下的暖光及倒影。波纹和星帘由 [island_sky.fsh](../../main/resources/assets/gytrinket/shaders/core/island_sky.fsh) 实时计算。修改日食方向时要同时核对 [island_light.fsh](../../main/resources/assets/gytrinket/shaders/core/island_light.fsh) 的 `KEY`。

在工程根目录运行第一行可只读核对现有纹理。第二行更新默认纹理，第三行生成可选资源包里的开阔海面。资源包内的图片使用同一个相对路径并保留线性过滤元数据。

```powershell
node src/tools/golden_island/horizon.js
node src/tools/golden_island/horizon.js --write
node src/tools/golden_island/horizon.js --aurora build/aurora/assets/gytrinket/textures/environment/island_horizon.png
```

在预览世界中，北岸面向古塔时应见屋脊与云底遮住日食的两处边缘。藤廊坐标为 (85.5, 113, −48.5)，偏航 −171.25°、俯仰 −6°。看向北方，切换极光潮汐后断拱、门下暖光和门影应同时消失，停用后应同时恢复。
