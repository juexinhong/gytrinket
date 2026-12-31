package com.gytrinket.gytrinket.mixin.compat;

import com.gytrinket.gytrinket.client.attack_mode.AttackModeClientUtil;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.gun.FireMode;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import net.minecraftforge.event.TickEvent;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.tacz.guns.client.input.ShootKey", remap = false)
abstract class TaczShootKeyMixin {
    @Inject(method = "autoShoot", at = @At("HEAD"), cancellable = true)
    private static void gytrinket$fireOncePerTick(TickEvent.ClientTickEvent event, CallbackInfo ci) {
        if (event.phase != TickEvent.Phase.END && AttackModeClientUtil.hasAssaultItem()) {
            ci.cancel();
        }
    }

    @Redirect(method = {"autoShoot", "autoShootController"}, at = @At(value = "FIELD",
            target = "Lcom/tacz/guns/api/item/gun/FireMode;AUTO:Lcom/tacz/guns/api/item/gun/FireMode;"))
    private static FireMode gytrinket$allowHeldFire() {
        var player = Minecraft.getInstance().player;
        if (player != null && AttackModeClientUtil.hasAssaultItem()) {
            FireMode mode = IGun.getMainhandFireMode(player);
            if (mode == FireMode.SEMI || mode == FireMode.BURST) {
                // 只放宽 ShootKey 的长按判断；实际开火仍读取枪械当前模式。
                return mode;
            }
        }
        return FireMode.AUTO;
    }
}
