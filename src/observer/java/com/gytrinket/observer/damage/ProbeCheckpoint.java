package com.gytrinket.observer.damage;

import net.neoforged.bus.GeneratedEventListener;
import net.neoforged.bus.api.Event;

/**
 * 插在真实监听器前面的“检查点”，见 {@link BusPatcher}。
 * <p>
 * 它不改变事件、不决定取消，只做一件事：把控制权和“下一个要跑的监听器”交给
 * {@link DamageProbe#checkpoint}，让探针能算出上一步改了多少。
 * <p>
 * 基类必须用 {@link GeneratedEventListener}：总线的 {@code EventListener} 是 sealed 的，
 * 只有它（以及 ConsumerEventHandler/SubscribeEventListener）是允许的子类。
 */
final class ProbeCheckpoint extends GeneratedEventListener {

    /** 紧接着要执行的监听器；{@code null} 表示这是该相位最后一个检查点。 */
    private final net.neoforged.bus.api.EventListener next;

    ProbeCheckpoint(net.neoforged.bus.api.EventListener next) {
        this.next = next;
    }

    boolean precedes(net.neoforged.bus.api.EventListener listener) {
        return next == listener;
    }

    @Override
    public void invoke(Event event) {
        DamageProbe.checkpoint(event, next);
    }

    @Override
    public String toString() {
        return "observer:checkpoint";
    }
}
