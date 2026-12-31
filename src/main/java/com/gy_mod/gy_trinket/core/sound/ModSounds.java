package com.gy_mod.gy_trinket.core.sound;

import com.gy_mod.gy_trinket.gytrinket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public class ModSounds {
    public static final DeferredRegister<SoundEvent> SOUND_EVENTS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, gytrinket.MODID);

    public static final RegistryObject<SoundEvent> SHIELD_HIT = SOUND_EVENTS.register("shield_hit",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(gytrinket.MODID, "shield_hit")));

    public static final RegistryObject<SoundEvent> TURRET_SHOOT = SOUND_EVENTS.register("turret_shoot",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(gytrinket.MODID, "turret_shoot")));

    public static final RegistryObject<SoundEvent> TURRET_RELOAD = SOUND_EVENTS.register("turret_reload",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(gytrinket.MODID, "turret_reload")));

    public static final RegistryObject<SoundEvent> TURRET_MISSILE_VOLLEY = SOUND_EVENTS.register("turret_missile_volley",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(gytrinket.MODID, "turret_missile_volley")));

    public static final RegistryObject<SoundEvent> TURRET_MISSILE_LAUNCH = SOUND_EVENTS.register("turret_missile_launch",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(gytrinket.MODID, "turret_missile_launch")));
    public static final RegistryObject<SoundEvent> CONSTRUCT_DEATH = SOUND_EVENTS.register("construct_death",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(gytrinket.MODID, "construct_death")));

    public static final RegistryObject<SoundEvent> GLAUCUS_SUMMON = glaucus("summon", 64);
    public static final RegistryObject<SoundEvent> GLAUCUS_ARRIVAL = glaucus("arrival", 96);
    public static final RegistryObject<SoundEvent> GLAUCUS_MAELSTROM_CHARGE = glaucus("maelstrom_charge", 72);
    public static final RegistryObject<SoundEvent> GLAUCUS_MAELSTROM_LOOP = glaucus("maelstrom_loop", 48);
    public static final RegistryObject<SoundEvent> GLAUCUS_VENOM_SPIT = glaucus("venom_spit", 64);
    public static final RegistryObject<SoundEvent> GLAUCUS_IMPACT = glaucus("impact", 32);
    public static final RegistryObject<SoundEvent> GLAUCUS_HURT = glaucus("hurt", 40);
    public static final RegistryObject<SoundEvent> GLAUCUS_DEATH = glaucus("death", 96);
    public static final RegistryObject<SoundEvent> GLAUCUS_SHATTER = glaucus("shatter", 56);
    public static final RegistryObject<SoundEvent> GLAUCUS_COLLAPSE = glaucus("collapse", 96);

    // 服务端广播半径与 sounds.json 的客户端衰减距离一致，远距离提示无需提高近处音量。
    private static RegistryObject<SoundEvent> glaucus(String name, float range) {
        String id = "glaucus_" + name;
        return SOUND_EVENTS.register(id, () -> SoundEvent.createFixedRangeEvent(
                new ResourceLocation(gytrinket.MODID, id), range));
    }
}
