package com.gytrinket.gytrinket.core.entity.construct.turret;

import com.gytrinket.gytrinket.core.entity.construct.ConstructData;
import net.minecraft.nbt.CompoundTag;

import java.util.UUID;

/**
 * 炮台构造体数据
 */
public class TurretConstructData extends ConstructData {

    private int variantFlags = 0;

    public TurretConstructData(String constructId, UUID entityUUID, double maxHealth) {
        super(constructId, entityUUID, maxHealth);
    }

    public int getVariantFlags() {
        return variantFlags;
    }

    public void setVariantFlags(int variantFlags) {
        this.variantFlags = variantFlags;
    }

    @Override
    public CompoundTag saveToNBT() {
        CompoundTag tag = super.saveToNBT();
        tag.putInt("variantFlags", variantFlags);
        return tag;
    }

    public static TurretConstructData loadFromNBT(CompoundTag tag) {
        String constructId = tag.getString("constructId");
        UUID entityUUID = tag.getUUID("entityUUID");
        double maxHealth = tag.getDouble("maxHealth");

        TurretConstructData data = new TurretConstructData(constructId, entityUUID, maxHealth);
        loadCommonFields(data, tag);
        if (tag.contains("variantFlags")) {
            data.setVariantFlags(tag.getInt("variantFlags"));
        }
        return data;
    }
}
