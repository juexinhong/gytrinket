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
}
