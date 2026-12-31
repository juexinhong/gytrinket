package com.gytrinket.shared.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelPart;

import java.util.*;
import java.util.function.BiPredicate;

/** 与原模型共享几何体，单独保留筛选后的关节树，避免修改共用模型的可见性。 */
final class ModelPartSubset {
    private final ModelPart filtered;
    private final Joint[] joints;
    private final Set<ModelPart.Cube> omitted;

    private record Joint(ModelPart source, ModelPart copy) {
        void sync() {
            copy.copyFrom(source);
            copy.visible = source.visible;
            copy.skipDraw = source.skipDraw;
        }
    }

    private ModelPartSubset(ModelPart filtered, Joint[] joints, Set<ModelPart.Cube> omitted) {
        this.filtered = filtered;
        this.joints = joints;
        this.omitted = omitted;
    }

    static ModelPartSubset full(ModelPart source) {
        return new ModelPartSubset(source, new Joint[0], Set.of());
    }

    boolean includes(ModelPart.Cube cube) {
        return !omitted.contains(cube);
    }

    ModelPart posedRoot() {
        for (Joint joint : joints) joint.sync();
        return filtered;
    }

    static ModelPartSubset select(ModelPart source, BiPredicate<ModelPart.Cube, PoseStack.Pose> keep) {
        Node root = new Node();
        Set<ModelPart.Cube> omitted = Collections.newSetFromMap(new IdentityHashMap<>());
        source.visit(new PoseStack(), (pose, path, index, cube) -> {
            if (!keep.test(cube, pose)) {
                omitted.add(cube);
                return;
            }
            Node node = root;
            if (!path.isEmpty()) {
                for (String child : path.substring(1).split("/")) {
                    node = node.children.computeIfAbsent(child, key -> new Node());
                }
            }
            node.cubes.add(cube);
        });
        List<Joint> joints = new ArrayList<>();
        ModelPart filtered = root.build(source, joints);
        return new ModelPartSubset(filtered, joints.toArray(Joint[]::new), omitted);
    }

    private static final class Node {
        final List<ModelPart.Cube> cubes = new ArrayList<>();
        final Map<String, Node> children = new LinkedHashMap<>();

        ModelPart build(ModelPart source, List<Joint> joints) {
            Map<String, ModelPart> parts = new LinkedHashMap<>();
            children.forEach((name, child) -> parts.put(name, child.build(source.getChild(name), joints)));
            ModelPart copy = new ModelPart(cubes, parts);
            joints.add(new Joint(source, copy));
            return copy;
        }
    }

}
