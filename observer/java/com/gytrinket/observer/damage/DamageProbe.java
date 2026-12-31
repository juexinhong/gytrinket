package com.gytrinket.observer.damage;

import com.gytrinket.observer.ObserverMod;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventListener;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.EntityInvulnerabilityCheckEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;
import org.slf4j.Logger;

import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * 伤害链探针：所有 mixin / 事件监听 / 事件总线钩子最终都汇到这里。
 * <p>
 * 一条链的生命周期：{@code hurt(...)} 进入时开链（记下血量、无敌帧、lastHurt 等状态），
 * 途中每经过一个环节追加一个 {@link DamageChain.Stage}，{@code hurt(...)} 返回时结链。
 * <p>
 * 所有公开方法都对异常做了兜底：这个工具绝对不能把游戏搞崩。
 */
public final class DamageProbe {

    private static final Logger LOGGER = ObserverMod.LOGGER;

    /** 总开关（{@code /dmgchain off}）。 */
    public static volatile boolean enabled = true;

    private static volatile boolean busHook;
    private static volatile int activeChains;
    private static volatile boolean errorLogged;

    // 钩子自检：/dmgchain status 里能看到哪个钩子没上去
    private static volatile boolean hookHurt;
    private static volatile boolean hookPlayerHurt;
    private static volatile boolean hookServerPlayerHurt;
    private static volatile boolean hookSetHealth;
    private static volatile boolean hookInvulnTicks;

    private static final ThreadLocal<Deque<Frame>> FRAMES = ThreadLocal.withInitial(ArrayDeque::new);

    private DamageProbe() {
    }

    // ================================================================== 帧

    private static final class Frame {
        final DamageChain chain;
        final boolean root;
        /** 3 = ServerPlayer.hurt，2 = Player.hurt，1 = LivingEntity.hurt。 */
        final int level;
        final String origin;
        final LivingEntity entity;
        final DamageSource source;
        final float amount;
        // 逐监听器归因的检查点状态
        Event cpEvent;
        EventSnapshots.Snap cpSnap;
        Object cpListener;

        Frame(DamageChain chain, boolean root, int level, String origin, LivingEntity entity,
              DamageSource source, float amount) {
            this.chain = chain;
            this.root = root;
            this.level = level;
            this.origin = origin;
            this.entity = entity;
            this.source = source;
            this.amount = amount;
        }
    }

    private static int levelOf(String origin) {
        return switch (origin) {
            case "ServerPlayer.hurt" -> 3;
            case "Player.hurt" -> 2;
            default -> 1;
        };
    }

    // ================================================================== 自检

    public static void markBusHook() {
        busHook = true;
    }

    public static boolean busHookActive() {
        return busHook || BusPatcher.installed();
    }

    public static String hookSummary() {
        return "ServerPlayer.hurt=" + (hookServerPlayerHurt ? "✓" : "✗")
                + " Player.hurt=" + (hookPlayerHurt ? "✓" : "✗")
                + " LivingEntity.hurt=" + (hookHurt ? "✓" : "✗")
                + " setHealth=" + (hookSetHealth ? "✓" : "✗")
                + " 无敌帧改写=" + (hookInvulnTicks ? "✓" : "✗");
    }

    /** 每 tick 末兜底清理：异常/中断留下的残帧会让全局计数一直 >0。 */
    public static void endOfTick() {
        try {
            DamageChainRecorder.closeStragglers();
            FRAMES.get().clear();
            activeChains = 0;
        } catch (Throwable throwable) {
            logError(throwable);
        }
    }

    // ================================================================== hurt 入口/出口（mixin 调用）

    public static void hurtEnter(LivingEntity entity, DamageSource source, float amount, String origin) {
        if (!enabled) {
            return;
        }
        try {
            if ("LivingEntity.hurt".equals(origin)) {
                hookHurt = true;
            } else if ("Player.hurt".equals(origin)) {
                hookPlayerHurt = true;
            } else if ("ServerPlayer.hurt".equals(origin)) {
                hookServerPlayerHurt = true;
            }
            if (!DamageChainRecorder.shouldRecord(entity)) {
                return;
            }
            int level = levelOf(origin);
            Deque<Frame> frames = FRAMES.get();
            Frame top = frames.peek();
            if (top != null && top.level > level && top.entity == entity) {
                // ServerPlayer.hurt -> Player.hurt -> LivingEntity.hurt 的同一跳，不另开链
                DamageChain chain = top.chain;
                if (Math.abs(top.amount - amount) > 1.0E-4F) {
                    chain.add(DamageChain.Kind.VANILLA, top.origin + " 前置（难度缩放等）", "minecraft",
                            "伤害 " + DamageChain.delta(top.amount, amount), top.amount, amount);
                } else {
                    chain.add(DamageChain.Kind.NOTE, "→ " + origin, "minecraft",
                            "amount=" + DamageChain.fmt(amount) + "（未变）");
                }
                frames.push(new Frame(chain, false, level, origin, entity, source, amount));
                return;
            }
            DamageChain chain = DamageChainRecorder.begin(entity, source, amount, origin);
            if (top != null) {
                chain.parentId = top.chain.id;
            }
            frames.push(new Frame(chain, true, level, origin, entity, source, amount));
            if (top == null) {
                activeChains++;
            }
            captureEnter(chain, entity, amount, origin);
        } catch (Throwable throwable) {
            logError(throwable);
        }
    }

    public static void hurtExit(LivingEntity entity, boolean result) {
        if (!enabled) {
            return;
        }
        try {
            Frame frame = popFrame(entity);
            if (frame == null) {
                return;
            }
            if (!frame.root) {
                frame.chain.add(DamageChain.Kind.NOTE, "← " + frame.origin + " 返回 " + result, "minecraft",
                        "该跳 amount=" + DamageChain.fmt(frame.amount));
                return;
            }
            DamageChain chain = frame.chain;
            captureExit(chain, entity);
            chain.hurtResult = result;
            conclude(chain, entity, frame.amount);
            if (chain.parentId < 0L) {
                activeChains--;
            }
            DamageChainRecorder.finish(chain);
        } catch (Throwable throwable) {
            logError(throwable);
        }
    }

    /**
     * 从栈顶向下找本次调用对应的帧；若中间夹了异常残留的帧，一并丢弃并结链。
     */
    private static Frame popFrame(LivingEntity entity) {
        Deque<Frame> frames = FRAMES.get();
        Frame head = frames.peek();
        if (head == null) {
            return null;
        }
        if (head.entity == entity) {
            frames.poll();
            return head;
        }
        Frame target = null;
        for (Frame candidate : frames) {
            if (candidate.entity == entity) {
                target = candidate;
                break;
            }
        }
        if (target == null) {
            return null;
        }
        while (!frames.isEmpty()) {
            Frame frame = frames.poll();
            if (frame == target) {
                return frame;
            }
            if (frame.root) {
                frame.chain.add(DamageChain.Kind.NOTE, "链异常中断（未正常返回）", "observer", "");
                if (frame.chain.parentId < 0L) {
                    activeChains--;
                }
                DamageChainRecorder.finish(frame.chain);
            }
        }
        return null;
    }

    private static void captureEnter(DamageChain chain, LivingEntity entity, float amount, String origin) {
        chain.callSite = ModNames.caller("net.minecraft.world.entity.LivingEntity.hurt",
                "net.minecraft.world.entity.player.Player.hurt");
        chain.add(DamageChain.Kind.CALL, "入口 " + origin, "minecraft", "amount=" + DamageChain.fmt(amount));
        chain.add(DamageChain.Kind.NOTE, "调用方", "", chain.callSite);

        chain.healthAtEnter = entity.getHealth();
        chain.absorptionAtEnter = entity.getAbsorptionAmount();
        chain.invulnTicksAtEnter = entity.invulnerableTime;
        chain.lastHurtAtEnter = lastHurt(entity);
        chain.hurtTimeAtEnter = entity.hurtTime;
        chain.add(DamageChain.Kind.NOTE, "状态@进入", "", stateText(entity, amount));
    }

    private static void captureExit(DamageChain chain, LivingEntity entity) {
        chain.healthAtExit = entity.getHealth();
        chain.absorptionAtExit = entity.getAbsorptionAmount();
        chain.invulnTicksAtExit = entity.invulnerableTime;
        chain.lastHurtAtExit = lastHurt(entity);
    }

    // ================================================================== 结论（伪无敌判定）

    private static void conclude(DamageChain chain, LivingEntity entity, float amountAtEnter) {
        chain.add(DamageChain.Kind.APPLY, "结果 hurt()=" + chain.hurtResult, "",
                "hp " + DamageChain.fmt(chain.healthAtEnter) + " → " + DamageChain.fmt(chain.healthAtExit)
                        + "，吸收 " + DamageChain.fmt(chain.absorptionAtEnter) + " → "
                        + DamageChain.fmt(chain.absorptionAtExit)
                        + "，无敌帧 " + chain.invulnTicksAtEnter + " → " + chain.invulnTicksAtExit
                        + "，lastHurt " + DamageChain.fmt(chain.lastHurtAtEnter) + " → "
                        + DamageChain.fmt(chain.lastHurtAtExit));

        if (chain.hurtResult) {
            chain.applied = chain.healthAtExit < chain.healthAtEnter - 1.0E-4F;
            if (!chain.applied && chain.zeroedAtPre) {
                chain.add(DamageChain.Kind.GATE, "伤害被清零", "", "hurt() 返回 true，但血量没变：伤害在事件里被改成了 0");
            }
            return;
        }

        String gate = null;
        if (chain.incomingSeen) {
            if (chain.canceled) {
                gate = "LivingIncomingDamageEvent 被取消";
            } else if (chain.iframePredicted) {
                chain.iframeBlocked = true;
                ensureIframeStage(chain);
                gate = "无敌帧吞伤：invulnerableTime=" + chain.invulnTicksAtEnter
                        + " > 10 且伤害 ≤ lastHurt=" + DamageChain.fmt(chain.lastHurtAtEnter);
            } else if (chain.zeroedAtPre) {
                gate = "伤害在 LivingDamageEvent.Pre 被清零";
            } else if (chain.fullyAbsorbed) {
                gate = "伤害全部被吸收（absorption）";
            } else {
                gate = "事件之后仍被拦下（伤害为 0 或 hurt() 内部其它判断）";
            }
        } else if (spawnInvulnerableTime(entity) > 0) {
            gate = "出生/重生保护：spawnInvulnerableTime=" + spawnInvulnerableTime(entity)
                    + " tick（原版登录/重生给 60；被模组刷高或反复重置就是“怎么打都不掉血”）";
        } else if (entity instanceof Player player && player.getAbilities().invulnerable) {
            gate = "玩家 abilities.invulnerable=true（创造/旁观，或模组给的“无敌”能力）";
        } else if (entity.isDeadOrDying()) {
            gate = "实体已经死亡（hp≤0）";
        } else if (entity.isSleeping()) {
            gate = "实体在睡觉";
        } else if (chain.invulnCheckSeen && chain.invulnCheckResult) {
            gate = "isInvulnerableTo() 返回 true（见上面的 EntityInvulnerabilityCheckEvent 阶段）";
        } else if (chain.invulnCheckSeen) {
            gate = "isInvulnerableTo() 返回 false，但伤害仍未进入处理（可能是模组覆写了 hurt）";
        } else if (!isVanillaClass(entity.getClass())) {
            gate = "实体类 " + entity.getClass().getName() + "[" + ModNames.ofClass(entity.getClass())
                    + "] 覆写了 hurt/isInvulnerableTo，在进入原版流程前就拦掉了";
        } else if (amountAtEnter == 0.0F) {
            gate = "传入伤害为 0";
        } else {
            gate = "未知拦截（未经过 IncomingDamage 事件，也没有明显状态异常）";
        }
        chain.add(DamageChain.Kind.GATE, "拦截原因", "", gate);
    }

    // ================================================================== 事件（DamageChainEvents 调用）

    public static void onIncomingFinal(LivingIncomingDamageEvent event) {
        if (!enabled) {
            return;
        }
        try {
            Frame frame = frameFor(event.getEntity());
            if (frame == null) {
                return;
            }
            DamageChain chain = frame.chain;
            chain.incomingSeen = true;
            String label = EventSnapshots.label(event);
            chain.add(DamageChain.Kind.EVENT, label + " 结束", "bus",
                    "原值 " + DamageChain.fmt(event.getOriginalAmount())
                            + " → 现值 " + DamageChain.fmt(event.getAmount())
                            + "，cancel=" + event.isCanceled()
                            + "，监听器 " + chain.listenerRuns.getOrDefault(label, 0) + " 个 / 改数值 "
                            + chain.listenerChanges.getOrDefault(label, 0) + " 个");
            if (event.isCanceled()) {
                chain.canceled = true;
            }
            float amount = event.getAmount();
            boolean bypassCooldown = false;
            try {
                bypassCooldown = event.getSource().is(DamageTypeTags.BYPASSES_COOLDOWN);
            } catch (Throwable ignored) {
            }
            if (!bypassCooldown && chain.invulnTicksAtEnter > 10
                    && !Float.isNaN(chain.lastHurtAtEnter)
                    && amount <= chain.lastHurtAtEnter + 1.0E-4F) {
                chain.iframePredicted = true;
            }
        } catch (Throwable throwable) {
            logError(throwable);
        }
    }

    /** 无敌帧判定阶段只在真正到那一步时插入，保证顺序和原版流程一致。 */
    private static void ensureIframeStage(DamageChain chain) {
        if (!chain.iframePredicted || chain.iframeStageAdded) {
            return;
        }
        chain.iframeStageAdded = true;
        chain.add(DamageChain.Kind.GATE, "无敌帧判定", "minecraft",
                "invulnerableTime=" + chain.invulnTicksAtEnter + " > 10 且 "
                        + DamageChain.fmt(chain.originalAmount) + " ≤ lastHurt="
                        + DamageChain.fmt(chain.lastHurtAtEnter) + " → 本次伤害会被吞掉");
    }

    public static void onShieldBlock(LivingShieldBlockEvent event) {
        if (!enabled) {
            return;
        }
        try {
            Frame frame = frameFor(event.getEntity());
            if (frame == null) {
                return;
            }
            String detail;
            if (event.getBlocked()) {
                detail = "blocked=true，格挡 " + DamageChain.fmt(event.getBlockedDamage())
                        + "，护盾耐久 " + DamageChain.fmt(event.shieldDamage())
                        + "，cancel=" + event.isCanceled()
                        + "（原版格挡=" + event.getOriginalBlock() + "）";
            } else {
                detail = "未格挡（原版格挡=" + event.getOriginalBlock()
                        + "，cancel=" + event.isCanceled() + "）";
            }
            frame.chain.add(DamageChain.Kind.EVENT, "LivingShieldBlockEvent 结束", "bus", detail);
            ensureIframeStage(frame.chain);
        } catch (Throwable throwable) {
            logError(throwable);
        }
    }

    public static void onDamagePre(LivingDamageEvent.Pre event) {
        if (!enabled) {
            return;
        }
        try {
            Frame frame = frameFor(event.getEntity());
            if (frame == null) {
                return;
            }
            DamageChain chain = frame.chain;
            ensureIframeStage(chain);
            DamageContainer container = event.getContainer();
            float armor = container.getReduction(DamageContainer.Reduction.ARMOR);
            float enchantments = container.getReduction(DamageContainer.Reduction.ENCHANTMENTS);
            float effects = container.getReduction(DamageContainer.Reduction.MOB_EFFECTS);
            float invulnerability = container.getReduction(DamageContainer.Reduction.INVULNERABILITY);
            LivingEntity entity = event.getEntity();
            StringBuilder detail = new StringBuilder();
            detail.append("护甲 -").append(DamageChain.fmt(armor));
            if (armor <= 0.0F && entity.getArmorValue() > 0) {
                detail.append("（有 ").append(entity.getArmorValue()).append(" 点护甲，但这次没减伤");
                boolean bypassArmor = false;
                try {
                    bypassArmor = event.getSource().is(DamageTypeTags.BYPASSES_ARMOR);
                } catch (Throwable ignored) {
                }
                detail.append(bypassArmor ? "：该伤害类型无视护甲）" : "）");
            } else {
                detail.append("（护甲值 ").append(entity.getArmorValue())
                        .append(" / 韧性 ").append(DamageChain.fmt(
                                (float) entity.getAttributeValue(Attributes.ARMOR_TOUGHNESS))).append('）');
            }
            if (effects > 0.0F) {
                detail.append("，抗性 -").append(DamageChain.fmt(effects));
            }
            if (enchantments > 0.0F) {
                detail.append("，附魔 -").append(DamageChain.fmt(enchantments));
            }
            if (effects <= 0.0F && enchantments <= 0.0F) {
                detail.append("，抗性/附魔 -0");
            }
            if (invulnerability > 0.0F) {
                detail.append("，无敌帧 -").append(DamageChain.fmt(invulnerability));
            }
            detail.append(" ⇒ ").append(DamageChain.fmt(container.getOriginalDamage()))
                    .append(" → ").append(DamageChain.fmt(event.getNewDamage()));
            chain.add(DamageChain.Kind.VANILLA, "原版减伤（actuallyHurt 内，Pre 之前）", "minecraft",
                    detail.toString());
            chain.add(DamageChain.Kind.EVENT, "LivingDamageEvent.Pre 结束", "bus",
                    "最终伤害 " + DamageChain.fmt(event.getNewDamage())
                            + "，监听器 " + chain.listenerRuns.getOrDefault(EventSnapshots.label(event), 0)
                            + " 个 / 改数值 "
                            + chain.listenerChanges.getOrDefault(EventSnapshots.label(event), 0) + " 个");
            if (event.getNewDamage() <= 0.0F && event.getOriginalDamage() > 0.0F) {
                chain.zeroedAtPre = true;
            }
        } catch (Throwable throwable) {
            logError(throwable);
        }
    }

    public static void onDamagePost(LivingDamageEvent.Post event) {
        if (!enabled) {
            return;
        }
        try {
            Frame frame = frameFor(event.getEntity());
            if (frame == null) {
                return;
            }
            DamageChain chain = frame.chain;
            float absorbed = event.getReduction(DamageContainer.Reduction.ABSORPTION);
            chain.postInvulnTicks = event.getPostAttackInvulnerabilityTicks();
            StringBuilder detail = new StringBuilder();
            detail.append("实际伤害 ").append(DamageChain.fmt(event.getNewDamage()));
            if (event.getBlockedDamage() > 0.0F) {
                detail.append("，格挡 ").append(DamageChain.fmt(event.getBlockedDamage()))
                        .append("，护盾耐久 ").append(DamageChain.fmt(event.getShieldDamage()));
            }
            if (absorbed > 0.0F) {
                detail.append("，吸收 -").append(DamageChain.fmt(absorbed));
            }
            detail.append("，本次后无敌帧 ").append(event.getPostAttackInvulnerabilityTicks()).append(" tick");
            chain.add(DamageChain.Kind.VANILLA, "结算 LivingDamageEvent.Post", "minecraft",
                    detail.toString());
            if (event.getNewDamage() <= 0.0F) {
                if (absorbed > 0.0F) {
                    chain.fullyAbsorbed = true;
                } else {
                    chain.zeroedAtPre = true;
                }
            }
        } catch (Throwable throwable) {
            logError(throwable);
        }
    }

    public static void onInvulnerabilityCheck(EntityInvulnerabilityCheckEvent event) {
        if (!enabled) {
            return;
        }
        try {
            if (!(event.getEntity() instanceof LivingEntity living)) {
                return;
            }
            Frame frame = frameFor(living);
            if (frame == null) {
                return;
            }
            DamageChain chain = frame.chain;
            chain.invulnCheckSeen = true;
            chain.invulnCheckResult = event.isInvulnerable();
            chain.add(DamageChain.Kind.GATE, "isInvulnerableTo", "minecraft",
                    "原版判定=" + event.getOriginalInvulnerability()
                            + " → 事件后=" + event.isInvulnerable()
                            + (event.isInvulnerable() ? "  ★ 本次伤害被直接拦下" : "（放行）"));
        } catch (Throwable throwable) {
            logError(throwable);
        }
    }

    public static void onDeathEvent(LivingDeathEvent event) {
        if (!enabled) {
            return;
        }
        try {
            Frame frame = frameFor(event.getEntity());
            if (frame == null) {
                return;
            }
            frame.chain.deathCanceled = event.isCanceled();
            frame.chain.add(DamageChain.Kind.SIDE, "死亡事件 LivingDeathEvent", "bus",
                    "cancel=" + event.isCanceled()
                            + (event.isCanceled() ? "  ★ 死亡被模组取消（不死）" : ""));
        } catch (Throwable throwable) {
            logError(throwable);
        }
    }

    public static void onHeal(LivingHealEvent event) {
        if (!enabled) {
            return;
        }
        try {
            Frame frame = frameFor(event.getEntity());
            if (frame == null) {
                return;
            }
            frame.chain.healthRestored = true;
            frame.chain.add(DamageChain.Kind.SIDE, "治疗事件 LivingHealEvent", "bus",
                    "amount=" + DamageChain.fmt(event.getAmount())
                            + "，cancel=" + event.isCanceled());
        } catch (Throwable throwable) {
            logError(throwable);
        }
    }

    // ================================================================== setHealth / 无敌帧改写（mixin 调用）

    public static void onSetHealth(LivingEntity entity, float oldHealth, float newHealth) {
        if (!enabled) {
            return;
        }
        try {
            hookSetHealth = true;
            if (!(newHealth > oldHealth + 0.01F) || !DamageChainRecorder.shouldRecord(entity)) return;
            newHealth = Math.min(newHealth, entity.getMaxHealth());
            float delta = newHealth - oldHealth;
            if (delta <= 0.01F) {
                return;
            }
            Frame frame = frameFor(entity);
            if (frame != null) {
                String caller = ModNames.caller("net.minecraft.world.entity.LivingEntity.setHealth");
                frame.chain.healthRestored = true;
                frame.chain.add(DamageChain.Kind.SIDE, "链内回血", caller,
                        "hp " + DamageChain.delta(oldHealth, newHealth));
                return;
            }
            if (delta < 2.0F) {
                return;
            }
            DamageChain chain = DamageChainRecorder.latestWithin(entity.getUUID(), entity.level().getGameTime(), 120);
            if (chain != null) {
                String caller = ModNames.caller("net.minecraft.world.entity.LivingEntity.setHealth");
                chain.healthRestored = true;
                String detail = "hp " + DamageChain.delta(oldHealth, newHealth) + "（受击后 6 秒内）";
                chain.add(DamageChain.Kind.SIDE, "事后回血", caller, detail);
                if (chain.finished && DamageChainRecorder.autoLog()) {
                    LOGGER.info("[damage] chain #{} 事后旁证：事后回血 {} {}", chain.id, caller, detail);
                }
            }
        } catch (Throwable throwable) {
            logError(throwable);
        }
    }

    public static void onInvulnerabilityTicksSet(DamageContainer container, int ticks) {
        if (!enabled) {
            return;
        }
        try {
            hookInvulnTicks = true;
            Frame frame = currentFrame();
            if (frame == null) {
                return;
            }
            frame.chain.postInvulnTicks = ticks;
            frame.chain.invulnTicksSetBy = ModNames.caller(
                    "net.neoforged.neoforge.common.damagesource.DamageContainer.setPostAttackInvulnerabilityTicks");
            frame.chain.add(DamageChain.Kind.VANILLA, "无敌帧被改写", frame.chain.invulnTicksSetBy,
                    "PostAttackInvulnerabilityTicks = " + ticks + " tick"
                            + (ticks > 20 ? "  ★ 超过原版 20，后续攻击会被吞" : "（原版 20）"));
        } catch (Throwable throwable) {
            logError(throwable);
        }
    }

    // ================================================================== 逐监听器归因（BusPatcher 检查点）

    /**
     * 每个 {@link ProbeCheckpoint} 都会调一次：先算出“上一个监听器改了什么”，再登记下一个监听器。
     * <p>
     * 检查点的排布是 {@code C0, L0, C1, L1, … Cn}：C_i 进来时上一个监听器 L(i-1) 刚跑完，
     * 所以 {@code frame.cpSnap → 当前快照} 的差就是 L(i-1) 的改动，归因对象也是它。
     */
    public static void checkpoint(Event event, EventListener next) {
        busHook = true;
        if (!enabled || activeChains == 0) {
            return;
        }
        try {
            Deque<Frame> frames = FRAMES.get();
            Frame frame = frames.peek();
            if (frame == null) {
                return;
            }
            EventSnapshots.Snap snap = EventSnapshots.snap(event);
            if (snap == null) {
                return;
            }
            String label = EventSnapshots.label(event);
            if (frame.cpEvent != event) {
                frame.cpEvent = event;
                frame.cpSnap = snap;
                frame.cpListener = next;
                if (next != null) {
                    frame.chain.listenerRuns.merge(label, 1, Integer::sum);
                }
                return;
            }
            Object previous = frame.cpListener;
            EventSnapshots.Snap before = frame.cpSnap;
            if (previous != null && before != null) {
                if (EventSnapshots.changed(event, before, snap)) {
                    recordChange(frame.chain, event, label, previous, before, snap);
                } else if (DamageChainRecorder.verbose()) {
                    frame.chain.add(DamageChain.Kind.LISTENER, label, ModNames.ofListener(previous),
                            ModNames.listenerDetail(previous) + "：（未改数值）");
                }
            }
            frame.cpSnap = snap;
            frame.cpListener = next;
            if (next != null) {
                frame.chain.listenerRuns.merge(label, 1, Integer::sum);
            } else {
                // 相位结束，下一次派发重新开始
                frame.cpEvent = null;
                frame.cpSnap = null;
                frame.cpListener = null;
            }
        } catch (Throwable throwable) {
            logError(throwable);
        }
    }

    private static void recordChange(DamageChain chain, Event event, String label, Object listener,
                                     EventSnapshots.Snap before, EventSnapshots.Snap after) {
        String mod = ModNames.ofListener(listener);
        chain.add(DamageChain.Kind.LISTENER, label, mod,
                ModNames.listenerDetail(listener) + "：" + EventSnapshots.describe(event, before, after));
        chain.listenerChanges.merge(label, 1, Integer::sum);
        if (after.canceled() && !before.canceled()) {
            chain.canceled = true;
            chain.zeroedBy = mod;
        }
        if (event instanceof LivingDamageEvent.Pre && after.value() <= 0.0F) {
            chain.zeroedAtPre = true;
            chain.zeroedBy = mod;
        }
        if (event instanceof LivingHealEvent) {
            chain.healthRestored = true;
        }
    }

    // ================================================================== 工具

    private static Frame frameFor(LivingEntity entity) {
        Deque<Frame> frames = FRAMES.get();
        if (frames.isEmpty()) {
            return null;
        }
        for (Frame frame : frames) {
            if (frame.entity == entity) {
                return frame;
            }
        }
        return null;
    }

    private static Frame currentFrame() {
        return FRAMES.get().peek();
    }

    private static boolean isVanillaClass(Class<?> type) {
        String name = type.getName();
        return name.startsWith("net.minecraft.") || name.startsWith("com.mojang.");
    }

    private static String stateText(LivingEntity entity, float amount) {
        StringBuilder out = new StringBuilder();
        out.append("hp=").append(DamageChain.fmt(entity.getHealth()))
                .append('/').append(DamageChain.fmt(entity.getMaxHealth()));
        out.append(" 吸收=").append(DamageChain.fmt(entity.getAbsorptionAmount()));
        out.append(" 护甲=").append(entity.getArmorValue())
                .append(" 韧性=").append(DamageChain.fmt((float) entity.getAttributeValue(Attributes.ARMOR_TOUGHNESS)));
        out.append(" 无敌帧=").append(entity.invulnerableTime);
        out.append(" lastHurt=").append(DamageChain.fmt(lastHurt(entity)));
        out.append(" hurtTime=").append(entity.hurtTime);
        out.append(" 伤害=").append(DamageChain.fmt(amount));
        if (entity instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
            out.append(" 模式=").append(serverPlayer.gameMode.getGameModeForPlayer().getName());
        }
        if (entity instanceof Player player && player.getAbilities().invulnerable) {
            out.append(" ★abilities.invulnerable");
        }
        if (entity.isDeadOrDying()) {
            out.append(" ★已死");
        }
        if (entity.isSleeping()) {
            out.append(" 睡觉");
        }
        if (entity.isInvulnerable()) {
            out.append(" ★invulnerable");
        }
        int spawnInvulnerable = spawnInvulnerableTime(entity);
        if (spawnInvulnerable > 0) {
            out.append(" ★出生保护=").append(spawnInvulnerable).append("tick");
        }
        MobEffectInstance resistance = entity.getEffect(MobEffects.DAMAGE_RESISTANCE);
        if (resistance != null) {
            out.append(" 抗性=").append(resistance.getAmplifier() + 1);
        }
        return out.toString();
    }

    private static final class LastHurtField {
        private static final Field FIELD = find("net.minecraft.world.entity.LivingEntity", "lastHurt");

        static float get(LivingEntity entity) {
            return readFloat(FIELD, entity, Float.NaN);
        }
    }

    /** {@code ServerPlayer.spawnInvulnerableTime} 是私有的出生保护计时。 */
    private static final class SpawnInvulnerableField {
        private static final Field FIELD = find("net.minecraft.server.level.ServerPlayer", "spawnInvulnerableTime");

        static int get(LivingEntity entity) {
            if (FIELD == null || !(entity instanceof net.minecraft.server.level.ServerPlayer)) {
                return -1;
            }
            try {
                return FIELD.getInt(entity);
            } catch (Throwable throwable) {
                return -1;
            }
        }
    }

    private static Field find(String className, String fieldName) {
        try {
            Class<?> type = Class.forName(className);
            Field field = type.getDeclaredField(fieldName);
            field.setAccessible(true);
            return field;
        } catch (Throwable throwable) {
            return null;
        }
    }

    private static float readFloat(Field field, Object target, float fallback) {
        if (field == null) {
            return fallback;
        }
        try {
            return field.getFloat(target);
        } catch (Throwable throwable) {
            return fallback;
        }
    }

    private static int spawnInvulnerableTime(LivingEntity entity) {
        return SpawnInvulnerableField.get(entity);
    }

    private static float lastHurt(LivingEntity entity) {
        return LastHurtField.get(entity);
    }

    private static void logError(Throwable throwable) {
        if (!errorLogged) {
            errorLogged = true;
            LOGGER.error("[damage] 伤害链探针异常（只会报一次）", throwable);
        }
    }
}
