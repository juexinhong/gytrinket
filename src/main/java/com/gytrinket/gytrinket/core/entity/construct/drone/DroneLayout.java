package com.gytrinket.gytrinket.core.entity.construct.drone;

import com.gytrinket.gytrinket.core.entity.construct.ConstructManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.Comparator;

/** 服务端每刻首次更新阵列时统一分配位置。槽位保存在各成员上，无需保留跨世界的实体引用。 */
final class DroneLayout {
    private static final Comparator<DroneConstructEntity> BY_ID = Comparator.comparingInt(Entity::getId);
    private static final Comparator<DroneConstructEntity> BY_ROLE =
            Comparator.comparing(DroneConstructEntity::isCommander).reversed().thenComparing(BY_ID);

    private DroneLayout() {}

    static void assign(LivingEntity owner, DroneConstructEntity self, long tick) {
        var members = new ArrayList<DroneConstructEntity>();
        var active = ConstructManager.getInstance().activeEntityView(owner.getUUID(), DroneConstructTypes.DRONE);
        boolean formation = self.isFormationArray();
        var behavior = self.getBehavior();
        int commanders = 0;
        for (Entity entity : active.values()) {
            if (entity instanceof DroneConstructEntity drone && drone.getLevel() == owner.getLevel()
                    && drone.isAlive() && !drone.isExploding() && drone.getBehavior() == behavior) {
                members.add(drone);
                if (formation && drone.isCommander()) commanders++;
            }
        }
        members.sort(formation ? BY_ROLE : BY_ID);
        DroneConstructEntity[] slots = formation ? new DroneConstructEntity[members.size()] : null;
        for (int i = 0; i < members.size(); i++) {
            int index = formation ? formationIndex(i, members.size(), commanders) : i;
            DroneConstructEntity drone = members.get(i);
            drone.assignSlot(tick, index, members.size());
            if (formation) slots[index] = drone;
        }
        if (formation) {
            int left = (slots.length + 1) / 2;
            for (int i = 0; i < slots.length; i++) {
                boolean end = i + 1 == left || i + 1 == slots.length;
                slots[i].linkFormation(end ? null : slots[i + 1]);
            }
        }
    }

    // 指挥官按 ID 交替排在左右翼前端，普通成员按 ID 先填左翼再填右翼。
    static int formationIndex(int rank, int total, int commanders) {
        int left = (total + 1) / 2;
        if (rank < commanders) return rank / 2 + (rank % 2 == 0 ? 0 : left);
        int index = rank - commanders / 2;
        return index < left ? index : rank;
    }
}
