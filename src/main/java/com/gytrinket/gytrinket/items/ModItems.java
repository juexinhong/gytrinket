package com.gytrinket.gytrinket.items;

import com.gytrinket.gytrinket.blocks.ModBlocks;
import com.gytrinket.gytrinket.core.entity.construct.drone.ModEntities;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public class ModItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(com.gytrinket.gytrinket.gytrinket.MODID);

    // 建材也可在创造模式中选取和摆放。
    public static final DeferredItem<BlockItem> INLAID_SLATE = ITEMS.registerSimpleBlockItem(ModBlocks.INLAID_SLATE);
    public static final DeferredItem<BlockItem> GOLDEN_LEAVES = ITEMS.registerSimpleBlockItem(ModBlocks.GOLDEN_LEAVES);
    public static final DeferredItem<BlockItem> ARCHIVE_STANDARD = ITEMS.registerSimpleBlockItem(ModBlocks.ARCHIVE_STANDARD);
    public static final DeferredItem<BlockItem> CLOUD_SILVER = ITEMS.registerSimpleBlockItem(ModBlocks.CLOUD_SILVER);
    public static final DeferredItem<BlockItem> CLOUD_LILAC = ITEMS.registerSimpleBlockItem(ModBlocks.CLOUD_LILAC);
    public static final DeferredItem<BlockItem> CLOUD_SHADOW = ITEMS.registerSimpleBlockItem(ModBlocks.CLOUD_SHADOW);
    public static final DeferredItem<BlockItem> CLOUD_PEARL = ITEMS.registerSimpleBlockItem(ModBlocks.CLOUD_PEARL);
    public static final DeferredItem<BlockItem> CLOUD_WISP = ITEMS.registerSimpleBlockItem(ModBlocks.CLOUD_WISP);
    public static final DeferredItem<BlockItem> AMBER_GLASS = ITEMS.registerSimpleBlockItem(ModBlocks.AMBER_GLASS);
    public static final DeferredItem<BlockItem> AMBER_GLASS_PANE = ITEMS.registerSimpleBlockItem(ModBlocks.AMBER_GLASS_PANE);
    public static final DeferredItem<BlockItem> STAR_GLASS = ITEMS.registerSimpleBlockItem(ModBlocks.STAR_GLASS);
    public static final DeferredItem<BlockItem> STAR_GLASS_PANE = ITEMS.registerSimpleBlockItem(ModBlocks.STAR_GLASS_PANE);
    public static final DeferredItem<BlockItem> GILDED_LAMP = ITEMS.registerSimpleBlockItem(ModBlocks.GILDED_LAMP);

    // 基础方块（物品形态用 BEWLR 渲染原生 3D 模型）
    public static final DeferredItem<BlockItem> LIGHT_POINT_CORE = ITEMS.register("light_point_core",
            () -> new LightPointCoreBlockItem(ModBlocks.LIGHT_POINT_CORE.get(), new Item.Properties()));

    // 蓝龙召唤信标方块物品
    public static final DeferredItem<BlockItem> GLAUCUS_SUMMON_BEACON = ITEMS.register("glaucus_summon_beacon",
            () -> new BlockItem(ModBlocks.GLAUCUS_SUMMON_BEACON.get(), new Item.Properties()));

    // 机身物品
    public static final DeferredItem<Item> GUARDIAN = ITEMS.registerSimpleItem("guardian", new Item.Properties()); // 哨卫机身
    public static final DeferredItem<Item> SWARM_MODULE = ITEMS.registerSimpleItem("mothership_body", new Item.Properties()); // 母舰机身
    public static final DeferredItem<Item> GHOST_FUSELAGE = ITEMS.registerSimpleItem("ghost_fuselage", new Item.Properties()); // 幽灵机身
    public static final DeferredItem<Item> ENGINEERING_FUSELAGE = ITEMS.registerSimpleItem("engineering_fuselage", new Item.Properties()); // 工程机身
    public static final DeferredItem<Item> ARCHITECT_FUSELAGE = ITEMS.registerSimpleItem("architect_fuselage", new Item.Properties()); // 缔造机身

    // 基础护盾物品
    public static final DeferredItem<Item> SHIELD_GY = ITEMS.registerSimpleItem("shield_gy", new Item.Properties()); // 基础护盾
    public static final DeferredItem<Item> SHIELD_GY1 = ITEMS.registerSimpleItem("shield_gy1", new Item.Properties()); // 基础护盾+
    public static final DeferredItem<Item> SHIELD_GY2 = ITEMS.registerSimpleItem("shield_gy2", new Item.Properties()); // 基础护盾++
    public static final DeferredItem<Item> SHIELD_GY3 = ITEMS.registerSimpleItem("shield_gy3", new Item.Properties()); // 基础护盾+++

    // 光环护盾物品
    public static final DeferredItem<Item> SHIELD_AURA_RING = ITEMS.registerSimpleItem("shield_aura_ring", new Item.Properties()); // 光环护盾
    public static final DeferredItem<Item> SHIELD_AURA_RING1 = ITEMS.registerSimpleItem("shield_aura_ring1", new Item.Properties()); // 光环护盾+
    public static final DeferredItem<Item> SHIELD_AURA_RING2 = ITEMS.registerSimpleItem("shield_aura_ring2", new Item.Properties()); // 光环护盾++
    public static final DeferredItem<Item> SHIELD_AURA_RING3 = ITEMS.registerSimpleItem("shield_aura_ring3", new Item.Properties()); // 光环护盾+++

    // 虹吸护盾物品
    public static final DeferredItem<Item> SHIELD_SIPHON = ITEMS.registerSimpleItem("shield_siphon", new Item.Properties()); // 虹吸护盾
    public static final DeferredItem<Item> SHIELD_SIPHON1 = ITEMS.registerSimpleItem("shield_siphon1", new Item.Properties()); // 虹吸护盾+
    public static final DeferredItem<Item> SHIELD_SIPHON2 = ITEMS.registerSimpleItem("shield_siphon2", new Item.Properties()); // 虹吸护盾++
    public static final DeferredItem<Item> SHIELD_SIPHON3 = ITEMS.registerSimpleItem("shield_siphon3", new Item.Properties()); // 虹吸护盾+++

    // 反射护盾物品
    public static final DeferredItem<Item> SHIELD_REFLECT = ITEMS.registerSimpleItem("shield_reflect", new Item.Properties()); // 反射护盾
    public static final DeferredItem<Item> SHIELD_REFLECT1 = ITEMS.registerSimpleItem("shield_reflect1", new Item.Properties()); // 反射护盾+
    public static final DeferredItem<Item> SHIELD_REFLECT2 = ITEMS.registerSimpleItem("shield_reflect2", new Item.Properties()); // 反射护盾++
    public static final DeferredItem<Item> SHIELD_REFLECT3 = ITEMS.registerSimpleItem("shield_reflect3", new Item.Properties()); // 反射护盾+++

    //增幅护盾物品
    public static final DeferredItem<Item> SHIELD_AMPLIFIER = ITEMS.registerSimpleItem("shield_amplifier", new Item.Properties()); // 增幅护盾
    public static final DeferredItem<Item> SHIELD_AMPLIFIER1 = ITEMS.registerSimpleItem("shield_amplifier1", new Item.Properties()); // 增幅护盾+
    public static final DeferredItem<Item> SHIELD_AMPLIFIER2 = ITEMS.registerSimpleItem("shield_amplifier2", new Item.Properties()); // 增幅护盾++
    public static final DeferredItem<Item> SHIELD_AMPLIFIER3 = ITEMS.registerSimpleItem("shield_amplifier3", new Item.Properties()); // 增幅护盾+++

    // 跃传护盾物品
    public static final DeferredItem<Item> SHIELD_WARP = ITEMS.registerSimpleItem("shield_warp", new Item.Properties()); // 跃传护盾
    public static final DeferredItem<Item> SHIELD_WARP1 = ITEMS.registerSimpleItem("shield_warp1", new Item.Properties()); // 跃传护盾+
    public static final DeferredItem<Item> SHIELD_WARP2 = ITEMS.registerSimpleItem("shield_warp2", new Item.Properties()); // 跃传护盾++
    public static final DeferredItem<Item> SHIELD_WARP3 = ITEMS.registerSimpleItem("shield_warp3", new Item.Properties()); // 跃传护盾+++

    // 框架物品
    public static final DeferredItem<Item> MODULAR_FRAMEWORK = ITEMS.registerSimpleItem("modular_framework", new Item.Properties()); // 模块化框架
    public static final DeferredItem<Item> CONSTRUCT_FRAME = ITEMS.registerSimpleItem("construct_frame", new Item.Properties()); // 构造体框架
    public static final DeferredItem<Item> MOVEMENT_FRAME = ITEMS.registerSimpleItem("movement_frame", new Item.Properties()); // 移动框架
    public static final DeferredItem<Item> LIFE_FRAME = ITEMS.registerSimpleItem("life_frame", new Item.Properties()); // 生命框架
    public static final DeferredItem<Item> ATTACK_FRAME = ITEMS.registerSimpleItem("attack_frame", new Item.Properties()); // 攻击框架
    public static final DeferredItem<Item> SHIELD_RECEIVER = ITEMS.register("shield_receiver", () -> new ShieldReceiverItem(new Item.Properties())); // 护盾接收器
    public static final DeferredItem<Item> WRENCH = ITEMS.register("wrench", () -> new WrenchItem(new Item.Properties())); // 扳手

    // 护盾值物品
    public static final DeferredItem<Item> SHIELD_AMPLIFIER_MODULE = ITEMS.registerSimpleItem("shield_amplifier_module", new Item.Properties()); // 护盾值提升模块
    public static final DeferredItem<Item> BARRIER_SHIELD_MODULE = ITEMS.registerSimpleItem("barrier_shield_module", new Item.Properties()); // 屏障护盾模块
    public static final DeferredItem<Item> REFLECT_SHIELD_MODULE = ITEMS.registerSimpleItem("reflect_shield_module", new Item.Properties()); // 反射护盾模块
    public static final DeferredItem<Item> ULTIMATE_SHIELD_MODULE = ITEMS.registerSimpleItem("ultimate_shield_module", new Item.Properties()); // 至高之盾模块

    // 护盾冷却物品
    public static final DeferredItem<Item> SHIELD_COOLDOWN_REDUCTION_MODULE = ITEMS.registerSimpleItem("shield_cooldown_reduction_module", new Item.Properties()); // 护盾冷却缩减模块
    public static final DeferredItem<Item> SHIELD_QUICK_CHARGE_MODULE = ITEMS.registerSimpleItem("shield_quick_charge_module", new Item.Properties()); // 闪充护盾模块
    public static final DeferredItem<Item> EXPLOSIVE_SHIELD_MODULE = ITEMS.registerSimpleItem("explosive_shield_module", new Item.Properties()); // 易爆护盾模块
    public static final DeferredItem<Item> ELECTRIC_ENERGY_RELEASE_MODULE = ITEMS.registerSimpleItem("electric_energy_release_module", new Item.Properties()); // 电能释放模块

    // 护盾效果物品
    public static final DeferredItem<Item> SHIELD_EFFECT_BOOST_MODULE = ITEMS.registerSimpleItem("shield_effect_boost_module", new Item.Properties()); // 护盾效果增强模块
    public static final DeferredItem<Item> DIVERGENT_SHIELD_MODULE = ITEMS.registerSimpleItem("divergent_shield_module", new Item.Properties()); // 发散护盾模块
    public static final DeferredItem<Item> FOCUSED_SHIELD_MODULE = ITEMS.registerSimpleItem("focused_shield_module", new Item.Properties()); // 收束护盾模块
    public static final DeferredItem<Item> WEAPONIZED_SHIELD_MODULE = ITEMS.registerSimpleItem("weaponized_shield_module", new Item.Properties()); // 武器化护盾模块

    // 生命物品
    public static final DeferredItem<Item> HEALTH_BOOST_MODULE = ITEMS.registerSimpleItem("health_boost_module", new Item.Properties()); // 生命提升模块
    public static final DeferredItem<Item> COATING_MODULE = ITEMS.registerSimpleItem("coating_module", new Item.Properties()); // 镀层模块
    public static final DeferredItem<Item> COLOSSUS_MODULE = ITEMS.registerSimpleItem("colossus_module", new Item.Properties()); // 巨像模块

    // 适应性装甲物品
    public static final DeferredItem<Item> ADAPTIVE_ARMOR_MODULE = ITEMS.registerSimpleItem("adaptive_armor_module", new Item.Properties()); // 适应性装甲模块
    public static final DeferredItem<Item> BOND_MODULE = ITEMS.registerSimpleItem("bond_module", new Item.Properties()); // 联结模块
    public static final DeferredItem<Item> CORE_ARMOR_MODULE = ITEMS.registerSimpleItem("core_armor_module", new Item.Properties()); // 核心装甲模块

    // 再生物品
    public static final DeferredItem<Item> REGEN_MODULE = ITEMS.registerSimpleItem("regen_module", new Item.Properties()); // 再生模块
    public static final DeferredItem<Item> QUICK_RECONSTRUCTION_MODULE = ITEMS.registerSimpleItem("quick_reconstruction_module", new Item.Properties()); // 快速重构模块
    public static final DeferredItem<Item> REGEN_SHIELD_MODULE = ITEMS.registerSimpleItem("regen_shield_module", new Item.Properties()); // 护盾再生模块

    // 协同物品
    public static final DeferredItem<Item> EFFICIENCY_MODULE = ITEMS.registerSimpleItem("efficiency_module", new Item.Properties()); // 效率模块
    public static final DeferredItem<Item> TRANSFORMATION_MODULE = ITEMS.registerSimpleItem("transformation_module", new Item.Properties()); // 转化模块
    public static final DeferredItem<Item> BINARY_PROTOCOL_MODULE = ITEMS.registerSimpleItem("binary_protocol_module", new Item.Properties()); // 二原协议模块

    // 攻击速度物品
    public static final DeferredItem<Item> FAST_SHOOTING_MODULE = ITEMS.registerSimpleItem("fast_shooting_module", new Item.Properties()); // 快速射击模块
    public static final DeferredItem<Item> BURST_FIRE_MODULE = ITEMS.registerSimpleItem("burst_fire_module", new Item.Properties()); // 点射模块
    public static final DeferredItem<Item> JOURNEY_MODULE = ITEMS.registerSimpleItem("journey_module", new Item.Properties()); // 征途模块
    public static final DeferredItem<Item> ASSAULT_MODULE = ITEMS.registerSimpleItem("assault_module", new Item.Properties()); // 强袭模块

    // 模块合成用弹药
    public static final DeferredItem<Item> EXPLOSIVE_ROUND = ITEMS.registerSimpleItem("explosive_round", new Item.Properties()); // 爆炸弹
    public static final DeferredItem<Item> IMPLOSION_ROUND = ITEMS.registerSimpleItem("implosion_round", new Item.Properties()); // 聚爆弹
    public static final DeferredItem<Item> HIGH_EXPLOSIVE_ROUND = ITEMS.registerSimpleItem("high_explosive_round", new Item.Properties()); // 高爆弹
    public static final DeferredItem<Item> GIANT_STAR_ROUND = ITEMS.registerSimpleItem("giant_star_round", new Item.Properties()); // 巨星弹
    public static final DeferredItem<Item> OVERCHARGE_ROUND = ITEMS.registerSimpleItem("overcharge_round", new Item.Properties()); // 超荷弹

    // 攻击伤害物品
    public static final DeferredItem<Item> GIANT_STAR_MODULE = ITEMS.registerSimpleItem("giant_star_module", new Item.Properties()); // 巨星弹模块
    public static final DeferredItem<Item> OVERCHARGE_MODULE = ITEMS.registerSimpleItem("overcharge_module", new Item.Properties()); // 超荷弹模块
    public static final DeferredItem<Item> CHARGED_ATTACK_MODULE = ITEMS.registerSimpleItem("charged_attack_module", new Item.Properties()); // 充能攻击模块

    // 爆炸类物品
    public static final DeferredItem<Item> EXPLOSION_RADIUS_MODULE = ITEMS.registerSimpleItem("explosion_radius_module", new Item.Properties()); // 爆炸半径模块
    public static final DeferredItem<Item> HIGH_EXPLOSIVE_MODULE = ITEMS.registerSimpleItem("high_explosive_module", new Item.Properties()); // 高爆模块
    public static final DeferredItem<Item> IMPLOSION_MODULE = ITEMS.registerSimpleItem("implosion_module", new Item.Properties()); // 聚爆模块

    // 速度物品
    public static final DeferredItem<Item> THRUST_BOOST_MODULE = ITEMS.registerSimpleItem("thrust_boost_module", new Item.Properties()); // 推进改良模块
    public static final DeferredItem<Item> AERODYNAMIC_FRAMEWORK_MODULE = ITEMS.registerSimpleItem("aerodynamic_framework_module", new Item.Properties()); // 流线构型模块
    public static final DeferredItem<Item> FLASH_MODULE = ITEMS.registerSimpleItem("flash_module", new Item.Properties()); // 闪现模块

    // 构造体物品
    public static final DeferredItem<Item> PRECISION_CONSTRUCT_MODULE = ITEMS.registerSimpleItem("precision_construct_module", new Item.Properties()); // 精密构造模块
    public static final DeferredItem<Item> SHIELD_TRANSFER_MODULE = ITEMS.registerSimpleItem("shield_transfer_module", new Item.Properties()); // 护盾移植模块
    public static final DeferredItem<Item> SELF_DESTRUCT_MODULE = ITEMS.registerSimpleItem("self_destruct_module", new Item.Properties()); // 自毁装置模块
    public static final DeferredItem<Item> TASKMASTER_MODULE = ITEMS.registerSimpleItem("taskmaster_module", new Item.Properties()); // 督战者模块

    // 无人机构建物品
    public static final DeferredItem<Item> DRONE_MODULE = ITEMS.registerSimpleItem("drone_module", new Item.Properties()); // 无人机模块
    public static final DeferredItem<Item> WIDE_PROTOCOL_MODULE = ITEMS.registerSimpleItem("wide_protocol_module", new Item.Properties()); // 宽限协议模块
    public static final DeferredItem<Item> ADVANCED_ENGINEERING_MODULE = ITEMS.registerSimpleItem("advanced_engineering_module", new Item.Properties()); // 高等工程模块

    // 突击无人机物品
    public static final DeferredItem<Item> ASSAULT_DRONE_MODULE = ITEMS.registerSimpleItem("assault_drone_module", new Item.Properties()); // 突击无人机模块
    public static final DeferredItem<Item> LAST_ORDER_MODULE = ITEMS.registerSimpleItem("last_order_module", new Item.Properties()); // 最后指令模块
    public static final DeferredItem<Item> LINE_FORMATION_MODULE = ITEMS.registerSimpleItem("line_formation_module", new Item.Properties()); // 列队阵列模块
    public static final DeferredItem<Item> WING_COMMANDER_MODULE = ITEMS.registerSimpleItem("wing_commander_module", new Item.Properties()); // 指挥官模块

    // 防御无人机物品
    public static final DeferredItem<Item> DEFENSE_DRONE_MODULE = ITEMS.registerSimpleItem("defense_drone_module", new Item.Properties()); // 防御无人机模块
    public static final DeferredItem<Item> COUNTER_PULSE_MODULE = ITEMS.registerSimpleItem("counter_pulse_module", new Item.Properties()); // 反制脉冲模块
    public static final DeferredItem<Item> ARC_BARRIER_MODULE = ITEMS.registerSimpleItem("arc_barrier_module", new Item.Properties()); // 弧形屏障模块
    public static final DeferredItem<Item> RESHAPING_MODULE = ITEMS.registerSimpleItem("reshaping_module", new Item.Properties()); // 重塑模块

    // 僚机物品
    public static final DeferredItem<Item> WINGMAN_MODULE = ITEMS.registerSimpleItem("wingman_module", new Item.Properties()); // 僚机模块
    public static final DeferredItem<Item> INTERCEPTOR_MODULE = ITEMS.registerSimpleItem("interceptor_module", new Item.Properties()); // 拦截机模块
    public static final DeferredItem<Item> EVOLUTION_MODULE = ITEMS.registerSimpleItem("evolution_module", new Item.Properties()); // 进化模块
    public static final DeferredItem<Item> NANO_REGEN_MODULE = ITEMS.registerSimpleItem("nano_regen_module", new Item.Properties()); // 纳米再生模块
    public static final DeferredItem<Item> SUPPRESSION_MODULE = ITEMS.registerSimpleItem("suppression_module", new Item.Properties()); // 压制模块
    public static final DeferredItem<Item> SHOCKWAVE_MODULE = ITEMS.registerSimpleItem("shockwave_module", new Item.Properties()); // 震撼弹模块

    // 炮台物品
    public static final DeferredItem<Item> TURRET_MODULE = ITEMS.registerSimpleItem("turret_module", new Item.Properties()); // 炮台模块
    public static final DeferredItem<Item> TURRET_POINT_DEFENSE_MODULE = ITEMS.registerSimpleItem("turret_point_defense_module", new Item.Properties()); // 据点防守模块
    public static final DeferredItem<Item> TURRET_WAR_MACHINE_MODULE = ITEMS.registerSimpleItem("turret_war_machine_module", new Item.Properties()); // 战争机器模块
    public static final DeferredItem<Item> TURRET_COUNTER_ARTILLERY_MODULE = ITEMS.registerSimpleItem("turret_counter_artillery_module", new Item.Properties()); // 炮火反制模块
    public static final DeferredItem<Item> PORTABLE_TURRET_PACK = ITEMS.register("portable_turret_pack",
            () -> new PortableTurretPackItem(new Item.Properties().stacksTo(1))); // 便携炮台包装
    public static final DeferredItem<Item> ETERNAL_TURRET = ITEMS.register("eternal_turret",
            () -> new PortableTurretPackItem(new Item.Properties().stacksTo(1))); // 永恒炮台
    public static final DeferredItem<Item> EMPTY_PORTABLE_TURRET_PACK = ITEMS.register("empty_portable_turret_pack",
            () -> new EmptyPortableTurretPackItem(new Item.Properties().stacksTo(16))); // 空便携炮台包装

    // 超越模块
    public static final DeferredItem<Item> CHARGED_SHIELD_MODULE = ITEMS.registerSimpleItem("charged_shield_module", new Item.Properties()); // 充能护盾模块
    public static final DeferredItem<Item> GRUDGE_MODULE = ITEMS.registerSimpleItem("grudge_module", new Item.Properties()); // 积怨模块
    public static final DeferredItem<Item> APEX_APPARATUS_MODULE = ITEMS.registerSimpleItem("apex_apparatus_module", new Item.Properties()); // 尖端器械模块
    public static final DeferredItem<Item> FURNACE_CORE_MODULE = ITEMS.registerSimpleItem("furnace_core_module", new Item.Properties()); // 炉心融解模块
    public static final DeferredItem<Item> INFUSE_MODULE = ITEMS.registerSimpleItem("infuse_module", new Item.Properties()); // 灌注弹模块

    // 零件
    public static final DeferredItem<Item> BEAM = ITEMS.registerSimpleItem("beam", new Item.Properties()); // 光束
    public static final DeferredItem<Item> BARRIER = ITEMS.registerSimpleItem("barrier", new Item.Properties()); // 屏障
    public static final DeferredItem<Item> ULTIMATE_SHIELD = ITEMS.registerSimpleItem("ultimate_shield", new Item.Properties()); // 至高之盾
    public static final DeferredItem<Item> CLOCK = ITEMS.registerSimpleItem("clock", new Item.Properties()); // 时钟
    public static final DeferredItem<Item> GALE = ITEMS.registerSimpleItem("gale", new Item.Properties()); // 旋风
    public static final DeferredItem<Item> LIGHT_BULB = ITEMS.registerSimpleItem("light_bulb", new Item.Properties()); // 电球
    public static final DeferredItem<Item> EFFECT_CORE = ITEMS.registerSimpleItem("effect_core", new Item.Properties()); // 效果核心
    public static final DeferredItem<Item> DIVERGENT_SHIELD = ITEMS.registerSimpleItem("divergent_shield", new Item.Properties()); // 发散护盾
    public static final DeferredItem<Item> CONVERGENT_SHIELD = ITEMS.registerSimpleItem("convergent_shield", new Item.Properties()); // 收束护盾
    public static final DeferredItem<Item> WEAPONIZED_CORE = ITEMS.registerSimpleItem("weaponized_core", new Item.Properties()); // 武器化核心
    public static final DeferredItem<Item> LIFE_ESSENCE = ITEMS.registerSimpleItem("life_essence", new Item.Properties()); // 生命精华
    public static final DeferredItem<Item> COATING = ITEMS.registerSimpleItem("coating", new Item.Properties()); // 镀层模块
    public static final DeferredItem<Item> STATUE = ITEMS.registerSimpleItem("statue", new Item.Properties()); // 雕像
    public static final DeferredItem<Item> ADAPTIVE_ARMOR = ITEMS.registerSimpleItem("adaptive_armor", new Item.Properties()); // 适应性装甲
    public static final DeferredItem<Item> BOND = ITEMS.registerSimpleItem("bond", new Item.Properties()); // 联结
    public static final DeferredItem<Item> CORE_ARMOR = ITEMS.registerSimpleItem("core_armor", new Item.Properties()); // 核心装甲
    public static final DeferredItem<Item> GEAR = ITEMS.registerSimpleItem("gear", new Item.Properties()); // 齿轮
    public static final DeferredItem<Item> TRANSMUTE_RUNE = ITEMS.registerSimpleItem("transmute_rune", new Item.Properties()); // 转化符
    public static final DeferredItem<Item> PROTOCOL = ITEMS.registerSimpleItem("protocol", new Item.Properties()); // 协议
    public static final DeferredItem<Item> PARTICLE_STREAM = ITEMS.registerSimpleItem("particle_stream", new Item.Properties()); // 粒子流
    public static final DeferredItem<Item> OVERCLOCK = ITEMS.registerSimpleItem("overclock", new Item.Properties()); // 超频
    public static final DeferredItem<Item> STAR_SPEAR = ITEMS.registerSimpleItem("star_spear", new Item.Properties()); // 星宇之矛
    public static final DeferredItem<Item> FOCUS_CORE = ITEMS.registerSimpleItem("focus_core", new Item.Properties()); // 聚能核心
    public static final DeferredItem<Item> THRUSTER = ITEMS.registerSimpleItem("thruster", new Item.Properties()); // 推进器
    public static final DeferredItem<Item> AERODYNAMIC_DESIGN_DRAFT = ITEMS.registerSimpleItem("aerodynamic_design_draft", new Item.Properties()); // 流线设计稿
    public static final DeferredItem<Item> COORDINATE = ITEMS.registerSimpleItem("coordinate", new Item.Properties()); // 坐标
    public static final DeferredItem<Item> PRECISION_CONSTRUCT_PART = ITEMS.registerSimpleItem("precision_construct_part", new Item.Properties()); // 精密构造零件
    public static final DeferredItem<Item> SHIELD_TRANSFER_PART = ITEMS.registerSimpleItem("shield_transfer_part", new Item.Properties()); // 护盾移植零件
    public static final DeferredItem<Item> DRONE_PART = ITEMS.registerSimpleItem("drone_part", new Item.Properties()); // 无人机零件
    public static final DeferredItem<Item> WIDE_PROTOCOL = ITEMS.registerSimpleItem("wide_protocol", new Item.Properties()); // 宽限协议
    public static final DeferredItem<Item> ADVANCED_ENGINEERING_PART = ITEMS.registerSimpleItem("advanced_engineering_part", new Item.Properties()); // 高等工程零件
    public static final DeferredItem<Item> ASSAULT_DRONE_PART = ITEMS.registerSimpleItem("assault_drone_part", new Item.Properties()); // 突击无人机零件
    public static final DeferredItem<Item> LAST_ORDER_PART = ITEMS.registerSimpleItem("last_order_part", new Item.Properties()); // 最后指令零件
    public static final DeferredItem<Item> LINE_FORMATION_PART = ITEMS.registerSimpleItem("line_formation_part", new Item.Properties()); // 列队阵列零件
    public static final DeferredItem<Item> WING_COMMANDER_PART = ITEMS.registerSimpleItem("wing_commander_part", new Item.Properties()); // 指挥官零件
    public static final DeferredItem<Item> DEFENSE_DRONE_PART = ITEMS.registerSimpleItem("defense_drone_part", new Item.Properties()); // 防御无人机零件
    public static final DeferredItem<Item> COUNTER_PULSE_PART = ITEMS.registerSimpleItem("counter_pulse_part", new Item.Properties()); // 反制脉冲零件
    public static final DeferredItem<Item> ARC_BARRIER_PART = ITEMS.registerSimpleItem("arc_barrier_part", new Item.Properties()); // 弧形屏障零件
    public static final DeferredItem<Item> RESHAPING_PART = ITEMS.registerSimpleItem("reshaping_part", new Item.Properties()); // 重塑零件
    public static final DeferredItem<Item> WINGMAN_PART = ITEMS.registerSimpleItem("wingman_part", new Item.Properties()); // 僚机零件
    public static final DeferredItem<Item> INTERCEPTOR_PART = ITEMS.registerSimpleItem("interceptor_part", new Item.Properties()); // 拦截机零件
    public static final DeferredItem<Item> EVOLUTION_PART = ITEMS.registerSimpleItem("evolution_part", new Item.Properties()); // 进化零件
    public static final DeferredItem<Item> SHOCKWAVE_PART = ITEMS.registerSimpleItem("shockwave_part", new Item.Properties()); // 震撼弹零件
    public static final DeferredItem<Item> NANO_REGEN_PART = ITEMS.registerSimpleItem("nano_regen_part", new Item.Properties()); // 纳米再生零件
    public static final DeferredItem<Item> SUPPRESSION_PART = ITEMS.registerSimpleItem("suppression_part", new Item.Properties()); // 压制零件
    public static final DeferredItem<Item> TURRET_PART = ITEMS.registerSimpleItem("turret_part", new Item.Properties()); // 炮台零件
    public static final DeferredItem<Item> TURRET_POINT_DEFENSE_PART = ITEMS.registerSimpleItem("turret_point_defense_part", new Item.Properties()); // 据点防守零件
    public static final DeferredItem<Item> TURRET_WAR_MACHINE_PART = ITEMS.registerSimpleItem("turret_war_machine_part", new Item.Properties()); // 战争机器零件
    public static final DeferredItem<Item> TURRET_COUNTER_ARTILLERY_PART = ITEMS.registerSimpleItem("turret_counter_artillery_part", new Item.Properties()); // 炮火反制零件
    public static final DeferredItem<Item> WAR_SOUL = ITEMS.registerSimpleItem("war_soul", new Item.Properties()); // 战魂

    // 督战者零件
    public static final DeferredItem<Item> TASKMASTER_PART = ITEMS.registerSimpleItem("taskmaster_part", new Item.Properties()); // 督战者零件

    // 代币（随机构建代币机制，默认代币；不可合成、无战利品掉落）
    public static final DeferredItem<Item> TOKEN = ITEMS.register("token", () -> new TokenItem(new Item.Properties().fireResistant())); // 代币（掉落物免疫常规销毁+头顶遮挡时穿透上浮）

    // 蓝龙掉落的光点核心扩容物品
    public static final DeferredItem<Item> LIGHT_CONDENSER = ITEMS.register("light_condenser",
            () -> new LightCondenserItem(new Item.Properties()));

    // 蓝龙 Boss 刷怪蛋
    public static final DeferredItem<Item> GLAUCUS_SPAWN_EGG = ITEMS.register("glaucus_spawn_egg",
            () -> new DeferredSpawnEggItem(ModEntities.GLAUCUS, 0x0F3286, 0x7CE8FF, new Item.Properties()));
}
