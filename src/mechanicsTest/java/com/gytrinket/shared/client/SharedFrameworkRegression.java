package com.gytrinket.shared.client;

import com.gytrinket.shared.bootstrap.ModuleOrder;
import com.gytrinket.shared.construct.ConstructAttributeTokens;
import com.gytrinket.shared.defs.DefinitionIndex;
import com.gytrinket.shared.display.DisplayOrder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public final class SharedFrameworkRegression {
    private SharedFrameworkRegression() {}

    public static void run() {
        displayOrder();
        constructAttributes();
        Module storage = new Module("storage", Set.of("registry"));
        Module network = new Module("network", Set.of());
        Module registry = new Module("registry", Set.of());
        check(ModuleOrder.resolve(List.of(storage, network, registry), Module::id, Module::requires)
                .equals(List.of(network, registry, storage)), "module dependencies and declaration order");
        rejected(List.of(storage), "missing module");
        rejected(List.of(network, network), "duplicate module");
        rejected(List.of(new Module("loop", Set.of("loop"))), "module cycle");

        List<String> lastTier = new ArrayList<>(List.of("a", "b"));
        List<Tree> trees = List.of(
                new Tree("construct", List.of(List.of("starter"), lastTier)),
                new Tree("construct", List.of(List.of("b", "c"))),
                new Tree("empty", List.of()));
        Map<String, Set<String>> finals = DefinitionIndex.finalModules(trees, Tree::category, Tree::tiers);
        lastTier.clear();
        check(finals.equals(Map.of("construct", Set.of("a", "b", "c"))), "final tiers are indexed independently");

        ShaderBackend vanilla = ShaderBackend.connect(false, null, null, null, null);
        check(!vanilla.isShadersEnabled() && vanilla.depthTexture(ShaderBackend.Depth.SCENE) == -1, "no shader mod");

        ShaderBackend backend = ShaderBackend.connect(true, ShaderApi.class, MockIris.class, Shadows.class, null);
        check(!backend.isShaderPackInUse(), "pack starts disabled");
        check(backend.depthTexture(ShaderBackend.Depth.SCENE) == -1, "no active pipeline at startup");
        ShaderApi.enabled = true;
        Shadows.active = true;
        check(backend.isShaderPackInUse() && backend.isRenderingShadows(), "live pack and fallback shadow state");
        Shadows.active = false;
        check(!backend.isRenderingShadows(), "shadow state can change within a frame");

        MockIris.MANAGER.pipeline = new Pipeline();
        check(backend.depthTexture(ShaderBackend.Depth.SCENE) == 7, "integer scene depth");
        check(backend.depthTexture(ShaderBackend.Depth.NO_HAND) == 11, "wrapped no-hand depth");
        check(backend.depthTexture(ShaderBackend.Depth.NO_TRANSLUCENTS) == 13, "opaque depth copy");
        check(Arrays.equals(backend.renderTargetSize(), new int[]{1280, 720}), "actual color texture size");
        check(Arrays.equals(backend.cachedTargetSize(), new int[]{1024, 576}), "cached target size");
        check(backend.bindDefaultFramebuffer(), "optional bind hook");
        check(backend.destroyPipeline() && backend.depthTexture(ShaderBackend.Depth.SCENE) == -1,
                "destroyed pipeline must not retain a stale depth id");

        MockIris.MANAGER.pipeline = new SecondPipeline();
        check(backend.depthTexture(ShaderBackend.Depth.SCENE) == 23, "pipeline implementation changes on reload");
        check(backend.depthTexture(ShaderBackend.Depth.NO_HAND) == -1, "absent depth copy");
        MockIris.MANAGER.pipeline = new UnknownPipeline();
        check(backend.depthTexture(ShaderBackend.Depth.SCENE) == -1, "unsupported depth wrapper falls back");
        ShaderApi.enabled = false;
        check(!backend.isShaderPackInUse(), "pack can be disabled again");
    }

    private static void displayOrder() {
        List<String> attributes = new ArrayList<>(List.of("other_z", "construct_wingman_damage_base",
                "shield_base", "attack_damage_independent", "player_health", "other_a",
                "attack_damage_percent", "attack_damage", "construct_turret_count_base"));
        attributes.sort(DisplayOrder.ATTRIBUTES);
        check(attributes.equals(List.of("attack_damage", "attack_damage_percent", "attack_damage_independent",
                "shield_base", "player_health", "construct_turret_count_base", "construct_wingman_damage_base",
                "other_a", "other_z")), "attribute categories, modifier order and extension fallback");
        check(DisplayOrder.category("global_damage_percent") == DisplayOrder.Category.ATTACK
                && DisplayOrder.category("construct_swarm_damage_independent") == DisplayOrder.Category.CONSTRUCT
                && DisplayOrder.category("other_z") == DisplayOrder.Category.OTHER, "attribute tab routing");

        List<String> items = new ArrayList<>(List.of("extension:shield_gy", "gytrinket:shield_gy3",
                "gytrinket:turret_module", "gytrinket:health_boost_module", "gytrinket:shield_gy",
                "gytrinket:fast_shooting_module", "gytrinket:shield_gy1"));
        items.sort(DisplayOrder.ITEMS);
        check(items.equals(List.of("gytrinket:fast_shooting_module", "gytrinket:shield_gy",
                "gytrinket:shield_gy1", "gytrinket:shield_gy3", "gytrinket:health_boost_module",
                "gytrinket:turret_module", "extension:shield_gy")), "item order, tiers and namespaces");
    }

    private static void constructAttributes() {
        List<String> tokens = new ArrayList<>();
        ConstructAttributeTokens.forEach("damage_base", (kind, value) -> tokens.add(value));
        check(tokens.isEmpty(), "unrelated attribute");
        ConstructAttributeTokens.forEach("construct_turret_point_defense_non_shield_basic_weapon_attack_speed_percent",
                (kind, value) -> tokens.add(kind + "/" + value));
        check(tokens.equals(List.of("TYPE/turret", "SOURCE/point_defense", "EXCLUSION/shield", "CATEGORY/basic",
                "EFFECT/weapon_attack_speed", "VALUE/percent")), "longest token and excluded category");
        tokens.clear();
        ConstructAttributeTokens.forEach("construct__weapon_attack_speedy_war_machine_damage_size_base_",
                (kind, value) -> tokens.add(kind + "/" + value));
        check(tokens.equals(List.of("CATEGORY/weapon", "TAG/attack", "TAG/speedy", "SOURCE/war_machine",
                "EFFECT/damage", "EFFECT/size", "VALUE/base")), "token boundaries, tags and source order");
    }

    private record Tree(String category, List<List<String>> tiers) {}

    private static void rejected(List<Module> modules, String invariant) {
        try {
            ModuleOrder.resolve(modules, Module::id, Module::requires);
        } catch (IllegalStateException expected) {
            return;
        }
        throw new AssertionError(invariant);
    }

    private static void check(boolean condition, String invariant) {
        if (!condition) {
            throw new AssertionError(invariant);
        }
    }

    private record Module(String id, Set<String> requires) {}

    public static final class ShaderApi {
        private static final ShaderApi INSTANCE = new ShaderApi();
        static boolean enabled;

        public static ShaderApi getInstance() {
            return INSTANCE;
        }

        public boolean isShaderPackInUse() {
            return enabled;
        }
    }

    public static final class Shadows {
        static boolean active;

        public static boolean areShadowsCurrentlyBeingRendered() {
            return active;
        }
    }

    public static final class MockIris {
        static final Manager MANAGER = new Manager();

        public static Manager getPipelineManager() {
            return MANAGER;
        }
    }

    public static final class Manager {
        Object pipeline;

        public Optional<Object> getPipeline() {
            return Optional.ofNullable(pipeline);
        }

        public void destroyPipeline() {
            pipeline = null;
        }
    }

    public static final class Pipeline {
        private final Targets renderTargets = new Targets();

        public void bindDefault() {}
    }

    public static final class SecondPipeline {
        private final SecondTargets renderTargets = new SecondTargets();
    }

    public static final class UnknownPipeline {
        private final UnknownTargets renderTargets = new UnknownTargets();
    }

    public static final class Targets {
        private final Texture[] targets = {new Texture(3)};
        private final int cachedWidth = 1024;
        private final int cachedHeight = 576;

        public int getDepthTexture() {
            return 7;
        }

        public Texture getDepthTextureNoHand() {
            return new Texture(11);
        }

        public Texture getDepthTextureNoTranslucents() {
            return new Texture(13);
        }
    }

    public static final class SecondTargets {
        public Texture getDepthTexture() {
            return new Texture(23);
        }
    }

    public static final class UnknownTargets {
        public String getDepthTexture() {
            return "unavailable";
        }
    }

    public record Texture(int id) {
        public int getTextureId() {
            return id;
        }

        public int getWidth() {
            return 1280;
        }

        public int getHeight() {
            return 720;
        }
    }
}
