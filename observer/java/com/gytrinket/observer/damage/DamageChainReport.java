package com.gytrinket.observer.damage;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.ArrayList;
import java.util.List;

/**
 * 把一条 {@link DamageChain} 渲染成聊天栏多行文本（同时能输出纯文本进日志）。
 * <p>
 * 目标：一屏之内看完「数值从多少变成多少、在哪一步、被谁改的、为什么最后没掉血」。
 */
public final class DamageChainReport {

    private static final int MAX_LINES = 90;

    private record Line(String text, ChatFormatting color, boolean bold) {
    }

    private DamageChainReport() {
    }

    public static List<Component> lines(DamageChain chain, boolean verbose) {
        DamageChain previous = DamageChainRecorder.previousOf(chain);
        List<Line> lines = build(chain, previous, verbose);
        List<Component> out = new ArrayList<>(lines.size());
        for (Line line : lines) {
            MutableComponent component = Component.literal(line.text());
            out.add(line.bold() ? component.withStyle(line.color(), ChatFormatting.BOLD)
                    : component.withStyle(line.color()));
        }
        return out;
    }

    public static String plain(DamageChain chain, boolean verbose) {
        DamageChain previous = DamageChainRecorder.previousOf(chain);
        StringBuilder out = new StringBuilder();
        for (Line line : build(chain, previous, verbose)) {
            out.append(line.text()).append('\n');
        }
        return out.toString();
    }

    // ------------------------------------------------------------------

    private static List<Line> build(DamageChain chain, DamageChain previous, boolean verbose) {
        List<Line> lines = new ArrayList<>();
        String entity = chain.entityName == null || chain.entityName.isEmpty() ? "?" : chain.entityName;

        lines.add(new Line("══ 伤害链 #" + chain.id + (chain.isNested() ? "（嵌套于 #" + chain.parentId + "）" : "")
                + " ▸ " + entity + "[" + ModNames.ofClassName(chain.entityClass) + "]"
                + "  t=" + chain.tick + "  dim=" + chain.dimension, ChatFormatting.GOLD, true));
        lines.add(new Line("   原始伤害 " + DamageChain.fmt(chain.originalAmount)
                + "   来源 " + chain.sourceText, ChatFormatting.GRAY, false));

        int shown = 0;
        for (DamageChain.Stage stage : chain.stages) {
            if (shown >= MAX_LINES) {
                lines.add(new Line("   …还有 " + (chain.stages.size() - shown + chain.droppedStages)
                        + " 个阶段未显示（完整内容见 logs/latest.log 里 [damage] 开头的记录）",
                        ChatFormatting.DARK_GRAY, false));
                break;
            }
            lines.add(stageLine(stage));
            shown++;
        }
        if (chain.droppedStages > 0) {
            lines.add(new Line("   …另有 " + chain.droppedStages + " 个阶段因超过单链上限被丢弃",
                    ChatFormatting.DARK_GRAY, false));
        }

        boolean suspicious = !chain.hurtResult || !chain.applied || chain.healthRestored || chain.deathCanceled;
        lines.add(new Line("── 结论 ──", suspicious ? ChatFormatting.RED : ChatFormatting.GREEN, true));
        for (String conclusion : conclusions(chain, previous)) {
            lines.add(new Line("   " + conclusion, suspicious ? ChatFormatting.RED : ChatFormatting.GREEN, false));
        }
        if (!verbose && !DamageProbe.busHookActive()) {
            lines.add(new Line("   注意：逐监听器归因未接线，只能看到事件级汇总（/dmgchain status 查看原因）。",
                    ChatFormatting.DARK_GRAY, false));
        }
        if (chain.listenerRuns.isEmpty() && chain.incomingSeen) {
            lines.add(new Line("   注意：这次没有捕获到任何事件监听器（总线接线可能未生效）。",
                    ChatFormatting.DARK_GRAY, false));
        }
        return lines;
    }

    private static Line stageLine(DamageChain.Stage stage) {
        String symbol = switch (stage.kind()) {
            case CALL -> "▶";
            case GATE -> "⛔";
            case VANILLA -> "▸";
            case EVENT -> "◆";
            case LISTENER -> "✎";
            case APPLY -> "●";
            case SIDE -> "!";
            case NOTE -> "·";
        };
        StringBuilder text = new StringBuilder("  ").append(symbol).append(' ');
        boolean suspicious = false;
        if (stage.hasValue()) {
            text.append(stage.label());
            if (stage.actor() != null && !stage.actor().isEmpty()) {
                text.append(" [").append(stage.actor()).append(']');
            }
            text.append("   ").append(DamageChain.delta(stage.before(), stage.after()));
            if (stage.detail() != null && !stage.detail().isEmpty()) {
                text.append("   ").append(stage.detail());
            }
            suspicious = true;
        } else {
            text.append(stage.label());
            if (stage.actor() != null && !stage.actor().isEmpty()) {
                text.append(" [").append(stage.actor()).append(']');
            }
            if (stage.detail() != null && !stage.detail().isEmpty()) {
                text.append("   ").append(stage.detail());
            }
            suspicious = stage.detail() != null && stage.detail().contains("★");
        }
        ChatFormatting color = switch (stage.kind()) {
            case CALL -> ChatFormatting.AQUA;
            case GATE -> suspicious ? ChatFormatting.RED : ChatFormatting.YELLOW;
            case VANILLA -> ChatFormatting.DARK_AQUA;
            case EVENT -> ChatFormatting.GOLD;
            case LISTENER -> stage.detail() != null && stage.detail().contains("未改数值")
                    ? ChatFormatting.DARK_GRAY : ChatFormatting.RED;
            case APPLY -> suspicious ? ChatFormatting.RED : ChatFormatting.GREEN;
            case SIDE -> ChatFormatting.LIGHT_PURPLE;
            case NOTE -> ChatFormatting.DARK_GRAY;
        };
        return new Line(text.toString(), color, false);
    }

    private static List<String> conclusions(DamageChain chain, DamageChain previous) {
        List<String> out = new ArrayList<>();
        if (!chain.hurtResult) {
            if (chain.incomingSeen && chain.canceled) {
                out.add("伪无敌：伤害被事件取消" + (chain.zeroedBy == null ? "（见 ✎ 行）" : "（" + chain.zeroedBy + "）"));
            } else if (chain.iframeBlocked) {
                out.add("伪无敌：伤害被无敌帧吞掉（invulnerableTime=" + chain.invulnTicksAtEnter
                        + " > 10，伤害 " + DamageChain.fmt(chain.originalAmount)
                        + " ≤ lastHurt=" + DamageChain.fmt(chain.lastHurtAtEnter) + "）");
            } else if (chain.zeroedAtPre) {
                out.add("伪无敌：伤害在 LivingDamageEvent.Pre 被清零"
                        + (chain.zeroedBy == null ? "" : "（" + chain.zeroedBy + "）"));
            } else if (chain.fullyAbsorbed) {
                out.add("伤害全部被吸收（absorption），血量没掉");
            } else if (!chain.incomingSeen) {
                out.add("伤害在进入 LivingIncomingDamageEvent 之前就被拦下（原因见最后一个 ⛔ 行）");
            } else {
                out.add("hurt() 返回 false，但没看到明确的事件/无敌帧拦截（原因见 ⛔ 行）");
            }
        } else if (!chain.applied) {
            out.add("hurt() 返回 true，但血量没变："
                    + (chain.zeroedAtPre ? "伤害被清零" : chain.fullyAbsorbed ? "伤害被全部吸收" : "实际伤害为 0"));
        } else {
            out.add("伤害正常生效：掉血 " + DamageChain.fmt(chain.healthAtEnter - chain.healthAtExit)
                    + "（hp " + DamageChain.fmt(chain.healthAtEnter) + " → "
                    + DamageChain.fmt(chain.healthAtExit) + "）");
        }

        if (chain.healthRestored) {
            out.add("旁证：血量被回补/治疗（见 ! 行），和「掉血 → 立刻回满」的伪无敌表现吻合");
        }
        if (chain.deathCanceled) {
            out.add("旁证：LivingDeathEvent 被取消（死亡本身被拦下）");
        }
        if (chain.postInvulnTicks > 20) {
            out.add("这条链把受击后无敌帧设成了 " + chain.postInvulnTicks + " tick"
                    + (chain.invulnTicksSetBy == null ? "" : "（改写者 " + chain.invulnTicksSetBy + "）")
                    + "，之后 10 tick 内的攻击都会被吞掉");
        }
        if (chain.iframeBlocked && previous != null && previous.postInvulnTicks > 20) {
            out.add("无敌帧来自上一次伤害链 #" + previous.id + "：那里把 PostAttackInvulnerabilityTicks 设成了 "
                    + previous.postInvulnTicks + " tick"
                    + (previous.invulnTicksSetBy == null ? "" : "（改写者 " + previous.invulnTicksSetBy + "）"));
        }
        if (!chain.incomingSeen && chain.invulnCheckSeen && !chain.invulnCheckResult
                && !chain.vanillaEntityClass()) {
            out.add("实体类不是原版类（" + chain.entityClass + "），它的 hurt/isInvulnerableTo 覆写可能直接吞掉了伤害");
        }
        return out;
    }
}
