package com.gytrinket.gytrinket.event;

import com.gytrinket.gytrinket.engine.bus.GyEvent;
import net.minecraft.world.entity.player.Player;

import java.util.UUID;

/**
 * 单个护盾实例破裂事件（多实例护盾）。
 * <p>
 * 与 {@link ShieldBreakEvent} 的区别：
 * <ul>
 *   <li>{@link ShieldBreakEvent}：<b>全部</b>护盾值从 &gt;0 变成 0（玩家级破盾），
 *       爆炸护盾 / 跃传护盾这类"整面护盾碎了"的机制挂在它上面；</li>
 *   <li>本事件：<b>某一个实例</b>的池量从 &gt;0 被扣成 0，而其它实例还有护盾值。
 *       一次实例变更里即使同时碎了多个实例，也只发一次 —— 破裂动画靠这个保证只播一遍。</li>
 * </ul>
 * 两者不会同时针对同一次变更发出：总量归零时只发 {@link ShieldBreakEvent}。
 */
public class ShieldInstanceBreakEvent implements GyEvent {

    private final UUID playerUUID;
    private final Player player;

    public ShieldInstanceBreakEvent(UUID playerUUID, Player player) {
        this.playerUUID = playerUUID;
        this.player = player;
    }

    public UUID getPlayerUUID() {
        return playerUUID;
    }

    public Player getPlayer() {
        return player;
    }
}
