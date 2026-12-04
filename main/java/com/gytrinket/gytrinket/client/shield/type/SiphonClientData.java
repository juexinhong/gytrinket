package com.gytrinket.gytrinket.client.shield.type;

import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.gytrinket.network.packet.SyncShieldMessage;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.TickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 虹吸护盾客户端显示数据：按物品实例分桶，
 * 多个虹吸实例各自独立平滑插值，并单调积分旋转相位以避免叠层/半径变化时跳变。
 */
@Mod.EventBusSubscriber(modid = gytrinket.MODID, value = Dist.CLIENT)
public class SiphonClientData {

    /** 单个物品实例的显示状态 */
    public static class State implements ShieldGroundRenderer.Layer {
        double previousAlpha, previousSize, previousStacks, previousPhase;

        public double alpha(float pt) { return Mth.lerp(pt, previousAlpha, displayAlpha); }
        public double size(float pt) { return Mth.lerp(pt, previousSize, displaySize); }
        public int shade() { return 204; }

        @Override
        public float intensity(float pt) {
            return Mth.clamp((float) (Mth.lerp(pt, previousStacks, displayStacks) / 10.0), 0f, 1f);
        }

        @Override
        public float phase(float pt) {
            return (float) Mth.lerp(pt, previousPhase, displayPhase);
        }

        public final String itemId;
        /** 最近一次同步中该实例是否存在（不存在时层数归零并回收） */
        public boolean active = false;
        public int targetStacks = 0;
        public double effectiveRadius = 1.0;
        public double displayStacks = 0;
        public double displayAlpha = 0;
        public double displaySize = 0;
        /** 单调递增的涡流旋转相位（弧度），绝不用 time * variableSpeed，杜绝叠层跳变 */
        public double displayPhase = 0;

        State(String itemId) {
            this.itemId = itemId;
        }
    }

    static final SiphonClientData LOCAL = new SiphonClientData();
    final Map<String, State> statesByItem = new HashMap<>();

    private static final double LERP_SPEED = 0.15;
    private static final double BASE_OMEGA = Mth.TWO_PI / 220.0;

    /** 共享：护盾转移保护实体（渲染位置用，与具体实例无关） */
    private static int[] protectedEntityIds = new int[0];

    SiphonClientData() {}

    public static void setProtectedEntityIds(int[] ids) {
        protectedEntityIds = ids != null ? ids : new int[0];
    }

    public static int[] getProtectedEntityIds() {
        return protectedEntityIds;
    }

    /** 同步：护盾类型状态按物品实例分桶更新（有效半径由服务端按实例下发） */
    public static void syncStates(List<SyncShieldMessage.ItemShieldState> states) {
        LOCAL.update(states);
    }

    void update(List<SyncShieldMessage.ItemShieldState> states) {
        for (State s : statesByItem.values()) {
            s.active = false;
        }
        for (SyncShieldMessage.ItemShieldState item : states) {
            if (item.siphonRadius <= 0) continue;
            State s = statesByItem.computeIfAbsent(item.itemId, SiphonClientData.State::new);
            s.active = true;
            s.targetStacks = item.siphonStacks;
            s.effectiveRadius = item.siphonRadius;
            // 首次出现时直接对齐半径，避免从 0 猛冲
            if (s.displaySize <= 0.001 && s.displayAlpha <= 0.001) {
                s.displaySize = s.effectiveRadius * 2.0;
                s.previousSize = s.displaySize;
            }
        }
    }

    /** 当前可渲染的实例列表（透明度大于阈值） */
    public static List<State> getRenderStates() {
        List<State> result = new ArrayList<>();
        for (State s : LOCAL.statesByItem.values()) {
            if (s.displayAlpha > 0.001) {
                result.add(s);
            }
        }
        return result;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!net.minecraft.client.Minecraft.getInstance().isPaused()) LOCAL.tick();
    }

    void tick() {
        statesByItem.values().removeIf(s -> !s.active && s.displayAlpha <= 0.001);

        for (State s : statesByItem.values()) {
            s.previousAlpha = s.displayAlpha;
            s.previousSize = s.displaySize;
            s.previousStacks = s.displayStacks;
            s.previousPhase = s.displayPhase;
            if (!s.active) {
                s.targetStacks = 0;
            }

            double diff = s.targetStacks - s.displayStacks;
            if (Math.abs(diff) > 0.005) {
                s.displayStacks += diff * LERP_SPEED;
                if (Math.abs(s.targetStacks - s.displayStacks) < 0.005) {
                    s.displayStacks = s.targetStacks;
                }
            } else {
                s.displayStacks = s.targetStacks;
            }

            // 单调积分角速度：叠层越高旋转略微加快，但相位永远连续无跳变
            double normIntensity = Mth.clamp(s.displayStacks / 10.0, 0.0, 1.0);
            s.displayPhase += BASE_OMEGA * (1.0 + 0.36 * normIntensity);
            if (s.displayPhase > 1000.0 * Mth.TWO_PI) {
                double wrap = 1000.0 * Mth.TWO_PI;
                s.displayPhase -= wrap;
                s.previousPhase -= wrap;
            }

            // 有目标或叠层>0时 active=true 保持稳定不透明度；仅当叠层归0且无目标时 active=false 渐隐消失
            double targetAlpha = s.active ? 0.94 : 0.0;
            double alphaDiff = targetAlpha - s.displayAlpha;
            if (Math.abs(alphaDiff) > 0.001) {
                s.displayAlpha += alphaDiff * LERP_SPEED;
                if (Math.abs(targetAlpha - s.displayAlpha) < 0.001) {
                    s.displayAlpha = targetAlpha;
                }
            } else {
                s.displayAlpha = targetAlpha;
            }

            if (s.active) {
                double targetSize = s.effectiveRadius * 2.0;
                double sizeDiff = targetSize - s.displaySize;
                if (Math.abs(sizeDiff) > 0.005) {
                    s.displaySize += sizeDiff * LERP_SPEED;
                    if (Math.abs(targetSize - s.displaySize) < 0.005) {
                        s.displaySize = targetSize;
                    }
                } else {
                    s.displaySize = targetSize;
                }
            }
        }
    }

    public static void reset() {
        LOCAL.statesByItem.clear();
        protectedEntityIds = new int[0];
    }
}
