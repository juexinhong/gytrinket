package com.gy_mod.gy_trinket.core.entity.construct.turret;

import com.gy_mod.gy_trinket.core.entity.construct.ConstructBuilder;
import com.gy_mod.gy_trinket.core.entity.construct.ConstructType;
import com.gy_mod.gy_trinket.core.entity.construct.IConstruct;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * 炮台实例构建器
 * <p>
 * 每个来源物品一个独立实例构建器，构建时间与产出参数均为物品级。
 */
public class TurretInstanceBuilder extends ConstructBuilder {
    private final String instanceKey;
    private final int buildTime;

    public TurretInstanceBuilder(Player player, ConstructType constructType, String instanceKey) {
        super(player, constructType);
        this.instanceKey = instanceKey;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        this.buildTime = TurretInstanceParams.getBuildTime(server, instanceKey);
    }

    public String getInstanceKey() {
        return instanceKey;
    }

    @Override
    protected int getEffectiveBuildTime() {
        return buildTime;
    }

    @Override
    protected IConstruct createConstruct() {
        return TurretConstructTypes.createTurretConstruct(getPlayer(), getConstructType(), instanceKey);
    }
}
