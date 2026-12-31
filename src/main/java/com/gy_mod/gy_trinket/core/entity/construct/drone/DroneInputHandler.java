package com.gy_mod.gy_trinket.core.entity.construct.drone;

import com.gy_mod.gy_trinket.gytrinket;
import com.gy_mod.gy_trinket.network.NetworkHandler;
import com.gy_mod.gy_trinket.network.packet.SwitchDroneArrayMessage;
import com.gy_mod.gy_trinket.network.packet.ToggleExecuteMessage;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 无人机输入处理器
 * <p>
 * 处理玩家输入来控制无人机：
 * <ul>
 *   <li>TAB键：切换阵列模式</li>
 *   <li>I键：切换斩杀归属开关</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = gytrinket.MODID, value = Dist.CLIENT)
public class DroneInputHandler {
    private static KeyMapping arraySwitchKey;
    private static KeyMapping executeToggleKey;
    private static KeyMapping architectSelfDestructKey;

    static {
        arraySwitchKey = new KeyMapping(
            "key.gytrinket.switch_array",
            InputConstants.Type.KEYSYM,
            InputConstants.KEY_TAB,
            "category.gytrinket.gameplay"
        );

        executeToggleKey = new KeyMapping(
            "key.gytrinket.toggle_execute",
            InputConstants.Type.KEYSYM,
            InputConstants.KEY_I,
            "category.gytrinket.gameplay"
        );
    }

    public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(arraySwitchKey);

        architectSelfDestructKey = new KeyMapping("key.gytrinket.architect_self_destruct",
                InputConstants.Type.KEYSYM, InputConstants.KEY_G, "category.gytrinket.gameplay");
        event.register(architectSelfDestructKey);        event.register(executeToggleKey);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            return;
        }

        if (arraySwitchKey.consumeClick()) {
            NetworkHandler.INSTANCE.sendToServer(new SwitchDroneArrayMessage());
        }

        if (executeToggleKey.consumeClick()) {
            NetworkHandler.INSTANCE.sendToServer(new ToggleExecuteMessage());
        }
        if (architectSelfDestructKey.consumeClick()) {
            com.gy_mod.gy_trinket.network.NetworkHandler.INSTANCE.sendToServer(new com.gy_mod.gy_trinket.network.packet.ArchitectSelfDestructMessage());
        }
    }
}
