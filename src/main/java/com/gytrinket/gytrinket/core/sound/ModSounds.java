package com.gytrinket.gytrinket.core.sound;

import com.gytrinket.gytrinket.gytrinket;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public class ModSounds {
    public static final DeferredRegister<SoundEvent> SOUND_EVENTS =
            DeferredRegister.create(BuiltInRegistries.SOUND_EVENT, gytrinket.MODID);

    public static final DeferredHolder<SoundEvent, SoundEvent> SHIELD_HIT = SOUND_EVENTS.register("shield_hit",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(gytrinket.MODID, "shield_hit")));

    public static final DeferredHolder<SoundEvent, SoundEvent> TURRET_SHOOT = SOUND_EVENTS.register("turret_shoot",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(gytrinket.MODID, "turret_shoot")));

    public static final DeferredHolder<SoundEvent, SoundEvent> TURRET_RELOAD = SOUND_EVENTS.register("turret_reload",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(gytrinket.MODID, "turret_reload")));

    public static final DeferredHolder<SoundEvent, SoundEvent> TURRET_MISSILE_VOLLEY = SOUND_EVENTS.register("turret_missile_volley",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(gytrinket.MODID, "turret_missile_volley")));

    public static final DeferredHolder<SoundEvent, SoundEvent> TURRET_MISSILE_LAUNCH = SOUND_EVENTS.register("turret_missile_launch",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(gytrinket.MODID, "turret_missile_launch")));

    public static final DeferredHolder<SoundEvent, SoundEvent> CONSTRUCT_DEATH = SOUND_EVENTS.register("construct_death",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(gytrinket.MODID, "construct_death")));

    public static final DeferredHolder<SoundEvent, SoundEvent> GLAUCUS_SUMMON = glaucus("summon", 64);
    public static final DeferredHolder<SoundEvent, SoundEvent> GLAUCUS_ARRIVAL = glaucus("arrival", 96);
    public static final DeferredHolder<SoundEvent, SoundEvent> GLAUCUS_MAELSTROM_CHARGE = glaucus("maelstrom_charge", 72);
    public static final DeferredHolder<SoundEvent, SoundEvent> GLAUCUS_MAELSTROM_LOOP = glaucus("maelstrom_loop", 48);
    public static final DeferredHolder<SoundEvent, SoundEvent> GLAUCUS_VENOM_SPIT = glaucus("venom_spit", 64);
    public static final DeferredHolder<SoundEvent, SoundEvent> GLAUCUS_IMPACT = glaucus("impact", 32);
    public static final DeferredHolder<SoundEvent, SoundEvent> GLAUCUS_HURT = glaucus("hurt", 40);
    public static final DeferredHolder<SoundEvent, SoundEvent> GLAUCUS_DEATH = glaucus("death", 96);
    public static final DeferredHolder<SoundEvent, SoundEvent> GLAUCUS_SHATTER = glaucus("shatter", 56);
    public static final DeferredHolder<SoundEvent, SoundEvent> GLAUCUS_COLLAPSE = glaucus("collapse", 96);

    // 服务端广播半径与 sounds.json 的客户端衰减距离一致，远距离提示无需提高近处音量。
    private static DeferredHolder<SoundEvent, SoundEvent> glaucus(String name, int range) {
        String id = "glaucus_" + name;
        return SOUND_EVENTS.register(id, () -> SoundEvent.createFixedRangeEvent(
                ResourceLocation.fromNamespaceAndPath(gytrinket.MODID, id), range));
    }
}
