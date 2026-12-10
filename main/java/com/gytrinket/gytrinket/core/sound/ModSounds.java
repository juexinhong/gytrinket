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
}
