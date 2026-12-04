package com.gytrinket.gytrinket.observer.mixin;

import com.gytrinket.gytrinket.observer.damage.BusPatcher;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.IEventBus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = ForgeHooks.class, remap = false)
public abstract class ForgeHooksMixin {
    @Redirect(method = {"onLivingAttack", "onPlayerAttack", "onLivingHurt", "onLivingDamage", "onLivingDeath", "onShieldBlock"},
            at = @At(value = "INVOKE", target = "Lnet/minecraftforge/eventbus/api/IEventBus;post(Lnet/minecraftforge/eventbus/api/Event;)Z"),
            require = 1)
    private static boolean observer$post(IEventBus bus, Event event) {
        return BusPatcher.post(bus, event);
    }
}
