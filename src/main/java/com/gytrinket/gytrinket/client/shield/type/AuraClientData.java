package com.gytrinket.gytrinket.client.shield.type;

import com.gytrinket.gytrinket.gytrinket;
import com.gytrinket.gytrinket.network.packet.SyncShieldMessage;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.api.distmarker.Dist;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 光环护盾客户端显示数据：按物品实例分桶，
 * 多个光环实例各自独立插值与渲染贴图
 */
@Mod.EventBusSubscriber(modid = com.gytrinket.gytrinket.gytrinket.MODID, value = Dist.CLIENT)
public class AuraClientData {

    /** 单个物品实例的显示状态 */
    public static class State implements ShieldGroundRenderer.Layer {
        double previousAlpha, previousSize;
        public double alpha(float pt) { return net.minecraft.util.Mth.lerp(pt, previousAlpha, displayAlpha); }
        public double size(float pt) { return net.minecraft.util.Mth.lerp(pt, previousSize, displaySize); }
        public int shade() { return 255; }

        public final String itemId;
        /** 最近一次同步中该实例是否存在（不存在时走淡出并回收） */
        public boolean active = false;
        public boolean damaging = false;
        public double effectiveRadius = 1.0;
        public double displayAlpha = 0;
        public double displaySize = 0;
        public int fadeOutTicks = FADE_OUT_DURATION;

        State(String itemId) {
            this.itemId = itemId;
        }
    }

    static final AuraClientData LOCAL = new AuraClientData();
    final Map<String, State> statesByItem = new HashMap<>();

    private static final int FADE_OUT_DURATION = 20;

    private static final double ALPHA_LERP_SPEED = 0.15;
    private static final double SIZE_LERP_SPEED = 0.15;

    AuraClientData() {}

    /** 同步：护盾类型状态按物品实例分桶更新（有效半径由服务端按实例下发） */
    public static void syncStates(List<SyncShieldMessage.ItemShieldState> states) {
        LOCAL.update(states);
    }

    void update(List<SyncShieldMessage.ItemShieldState> states) {
        for (State s : statesByItem.values()) {
            s.active = false;
        }
        for (SyncShieldMessage.ItemShieldState item : states) {
            if (item.auraRadius <= 0) continue;
            State s = statesByItem.computeIfAbsent(item.itemId, AuraClientData.State::new);
            s.active = true;
            s.damaging = item.auraDamaging;
            s.effectiveRadius = item.auraRadius;
            if (s.damaging) {
                s.fadeOutTicks = 0;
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
        // 回收：同步列表中已消失且淡出完毕的实例
        statesByItem.values().removeIf(s -> !s.active && s.displayAlpha <= 0.001);

        for (State s : statesByItem.values()) {
            s.previousAlpha = s.displayAlpha;
            s.previousSize = s.displaySize;
            if (!s.active) {
                s.damaging = false;
            }

            // 超时检测：damaging为true但长时间未收到确认包，自动设为false

            double targetAlpha;
            if (s.damaging) {
                targetAlpha = 1.0;
            } else {
                if (s.fadeOutTicks < FADE_OUT_DURATION) s.fadeOutTicks++;
                if (s.fadeOutTicks >= FADE_OUT_DURATION) {
                    targetAlpha = 0.0;
                } else {
                    targetAlpha = 1.0 - (double) s.fadeOutTicks / FADE_OUT_DURATION;
                }
            }

            double alphaDiff = targetAlpha - s.displayAlpha;
            if (Math.abs(alphaDiff) > 0.001) {
                s.displayAlpha += alphaDiff * ALPHA_LERP_SPEED;
                if (Math.abs(targetAlpha - s.displayAlpha) < 0.001) {
                    s.displayAlpha = targetAlpha;
                }
            } else {
                s.displayAlpha = targetAlpha;
            }

            double targetSize = s.effectiveRadius * 2.0;

            double sizeDiff = targetSize - s.displaySize;
            if (Math.abs(sizeDiff) > 0.01) {
                s.displaySize += sizeDiff * SIZE_LERP_SPEED;
                if (Math.abs(targetSize - s.displaySize) < 0.01) {
                    s.displaySize = targetSize;
                }
            } else {
                s.displaySize = targetSize;
            }
        }
    }

    public static void reset() {
        LOCAL.statesByItem.clear();
    }
}
