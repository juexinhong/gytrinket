package com.gytrinket.shared.client;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Optional;

/** Optional Iris/Oculus integration. The loader decides where each effect renders. */
public final class ShaderBackend {
    private static final String[] IRIS_PACKAGES = {"net.irisshaders.iris", "net.coderbot.iris"};
    private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();

    private static final ClassValue<PipelineHooks> PIPELINES = new ClassValue<>() {
        @Override
        protected PipelineHooks computeValue(Class<?> type) {
            return new PipelineHooks(field(type, "renderTargets", Object.class), method(type, "bindDefault", false, void.class));
        }
    };
    private static final ClassValue<TargetHooks> TARGETS = new ClassValue<>() {
        @Override
        protected TargetHooks computeValue(Class<?> type) {
            return new TargetHooks(
                    DepthReader.resolve(type, "getDepthTexture"),
                    DepthReader.resolve(type, "getDepthTextureNoHand"),
                    DepthReader.resolve(type, "getDepthTextureNoTranslucents"),
                    field(type, "targets", Object.class),
                    field(type, "cachedWidth", int.class),
                    field(type, "cachedHeight", int.class));
        }
    };
    private static final ClassValue<MethodHandle> TEXTURE_IDS = new ClassValue<>() {
        @Override
        protected MethodHandle computeValue(Class<?> type) {
            return method(type, "getTextureId", false, int.class);
        }
    };
    private static final ClassValue<TargetSize> COLOR_TARGET_SIZES = new ClassValue<>() {
        @Override
        protected TargetSize computeValue(Class<?> type) {
            return new TargetSize(method(type, "getWidth", false, int.class), method(type, "getHeight", false, int.class));
        }
    };

    private final boolean irisLoaded;
    private final boolean optifineLoaded;
    private final MethodHandle enabled;
    private final MethodHandle shadowPass;
    private final MethodHandle shadowPassFallback;
    private final MethodHandle optifineShaders;
    private final MethodHandle managerGetter;
    private final MethodHandle pipelineGetter;
    private final MethodHandle destroyPipeline;

    private ShaderBackend(boolean irisLoaded, boolean optifineLoaded, MethodHandle enabled,
                          MethodHandle shadowPass, MethodHandle shadowPassFallback, MethodHandle optifineShaders,
                          MethodHandle managerGetter, MethodHandle pipelineGetter, MethodHandle destroyPipeline) {
        this.irisLoaded = irisLoaded;
        this.optifineLoaded = optifineLoaded;
        this.enabled = enabled;
        this.shadowPass = shadowPass;
        this.shadowPassFallback = shadowPassFallback;
        this.optifineShaders = optifineShaders;
        this.managerGetter = managerGetter;
        this.pipelineGetter = pipelineGetter;
        this.destroyPipeline = destroyPipeline;
    }

    public static ShaderBackend connect(boolean irisLoaded, ClassLoader loader) {
        Class<?> optifine = load("net.optifine.Config", loader);
        if (!irisLoaded) {
            return connect(false, null, null, null, optifine);
        }

        Class<?> api = null;
        Class<?> iris = null;
        Class<?> shadows = null;
        // Older Oculus exposes the modern API alongside its older pipeline classes.
        for (String prefix : IRIS_PACKAGES) {
            if (api == null) {
                api = load(prefix + ".api.v0.IrisApi", loader);
            }
            if (iris == null) {
                iris = load(prefix + ".Iris", loader);
            }
            if (shadows == null) {
                shadows = load(prefix + ".shadows.ShadowRenderingState", loader);
            }
            if (shadows == null) {
                shadows = load(prefix + ".pipeline.ShadowRenderingState", loader);
            }
        }
        return connect(true, api, iris, shadows, optifine);
    }

    static ShaderBackend connect(boolean irisLoaded, Class<?> api, Class<?> iris, Class<?> shadows, Class<?> optifine) {
        MethodHandle instance = method(api, "getInstance", true, Object.class);
        MethodHandle enabled = instanceQuery(instance, method(api, "isShaderPackInUse", false, boolean.class));
        MethodHandle shadowPass = instanceQuery(instance, method(api, "isRenderingShadowPass", false, boolean.class));
        MethodHandle shadowFallback = method(shadows, "areShadowsCurrentlyBeingRendered", true, boolean.class);
        MethodHandle optifineShaders = method(optifine, "isShaders", true, boolean.class);

        Method getter = findMethod(iris, "getPipelineManager");
        Class<?> manager = getter == null ? null : getter.getReturnType();
        MethodHandle managerGetter = handle(getter, true, Object.class);
        MethodHandle pipelineGetter = method(manager, "getPipelineNullable", false, Object.class);
        if (pipelineGetter == null) {
            pipelineGetter = method(manager, "getPipeline", false, Object.class);
        }
        return new ShaderBackend(irisLoaded, optifine != null, enabled, shadowPass, shadowFallback, optifineShaders,
                managerGetter, pipelineGetter, method(manager, "destroyPipeline", false, void.class));
    }

    public boolean isIrisLoaded() {
        return irisLoaded;
    }

    public boolean isOptifineLoaded() {
        return optifineLoaded;
    }

    public boolean isShaderPackInUse() {
        return query(enabled, null);
    }

    public boolean isShadersEnabled() {
        return irisLoaded ? isShaderPackInUse() : query(optifineShaders, null);
    }

    public boolean isRenderingShadows() {
        return query(shadowPass, shadowPassFallback);
    }

    public enum Depth {
        SCENE, NO_HAND, NO_TRANSLUCENTS
    }

    /** The caller chooses the depth copy appropriate for its framebuffer. */
    public int depthTexture(Depth depth) {
        Object targets = renderTargets();
        if (targets == null) {
            return -1;
        }
        TargetHooks hooks = TARGETS.get(targets.getClass());
        DepthReader reader = switch (depth) {
            case SCENE -> hooks.depth();
            case NO_HAND -> hooks.noHand();
            case NO_TRANSLUCENTS -> hooks.noTranslucents();
        };
        return reader.readTextureId(targets);
    }

    public int[] renderTargetSize() {
        Object targets = renderTargets();
        if (targets == null) {
            return null;
        }
        Object buffers = read(TARGETS.get(targets.getClass()).colorTargets(), targets);
        if (!(buffers instanceof Object[] array) || array.length == 0 || array[0] == null) {
            return null;
        }
        Object first = array[0];
        TargetSize access = COLOR_TARGET_SIZES.get(first.getClass());
        return size(readInt(access.width(), first), readInt(access.height(), first));
    }

    public int[] cachedTargetSize() {
        Object targets = renderTargets();
        if (targets == null) {
            return null;
        }
        TargetHooks hooks = TARGETS.get(targets.getClass());
        return size(readInt(hooks.width(), targets), readInt(hooks.height(), targets));
    }

    public boolean bindDefaultFramebuffer() {
        Object pipeline = pipeline();
        return pipeline != null && run(PIPELINES.get(pipeline.getClass()).bindDefault(), pipeline);
    }

    public boolean destroyPipeline() {
        return destroyPipeline != null && run(destroyPipeline, manager());
    }

    private Object renderTargets() {
        Object pipeline = pipeline();
        return pipeline == null ? null : read(PIPELINES.get(pipeline.getClass()).targets(), pipeline);
    }

    private Object pipeline() {
        Object value = pipelineGetter == null ? null : read(pipelineGetter, manager());
        return value instanceof Optional<?> optional ? optional.orElse(null) : value;
    }

    private Object manager() {
        if (managerGetter != null) {
            try {
                return (Object) managerGetter.invokeExact();
            } catch (Throwable failure) {
                rethrowFatal(failure);
            }
        }
        return null;
    }

    private static int[] size(int width, int height) {
        return width > 0 && height > 0 ? new int[]{width, height} : null;
    }

    private static boolean query(MethodHandle getter, MethodHandle fallback) {
        if (getter != null) {
            try {
                return (boolean) getter.invokeExact();
            } catch (Throwable failure) {
                rethrowFatal(failure);
            }
        }
        if (fallback != null) {
            try {
                return (boolean) fallback.invokeExact();
            } catch (Throwable failure) {
                rethrowFatal(failure);
            }
        }
        return false;
    }

    private static Object read(MethodHandle getter, Object target) {
        if (getter != null && target != null) {
            try {
                return (Object) getter.invokeExact(target);
            } catch (Throwable failure) {
                rethrowFatal(failure);
            }
        }
        return null;
    }

    private static int readInt(MethodHandle getter, Object target) {
        if (getter != null) {
            try {
                return (int) getter.invokeExact(target);
            } catch (Throwable failure) {
                rethrowFatal(failure);
            }
        }
        return -1;
    }

    private static boolean run(MethodHandle action, Object target) {
        if (action != null && target != null) {
            try {
                action.invokeExact(target);
                return true;
            } catch (Throwable failure) {
                rethrowFatal(failure);
            }
        }
        return false;
    }

    private static MethodHandle instanceQuery(MethodHandle instance, MethodHandle query) {
        return instance == null || query == null ? null : MethodHandles.filterReturnValue(instance, query);
    }

    private static MethodHandle method(Class<?> type, String name, boolean isStatic, Class<?> result) {
        return handle(findMethod(type, name), isStatic, result);
    }

    private static MethodHandle handle(Method method, boolean isStatic, Class<?> result) {
        if (method == null || Modifier.isStatic(method.getModifiers()) != isStatic
                || (result == void.class) != (method.getReturnType() == void.class)) {
            return null;
        }
        try {
            MethodType signature = isStatic ? MethodType.methodType(result) : MethodType.methodType(result, Object.class);
            return unreflect(method).asType(signature);
        } catch (IllegalAccessException | RuntimeException | LinkageError failure) {
            return null;
        }
    }

    private static MethodHandle unreflect(Method method) throws IllegalAccessException {
        try {
            return LOOKUP.unreflect(method);
        } catch (IllegalAccessException inaccessible) {
            // Some loaders use separate modules for optional integrations.
            try {
                return MethodHandles.publicLookup().unreflect(method);
            } catch (IllegalAccessException notPubliclyExported) {
                if (!method.trySetAccessible()) {
                    throw inaccessible;
                }
                return LOOKUP.unreflect(method);
            }
        }
    }

    private static Method findMethod(Class<?> type, String name) {
        if (type != null) {
            try {
                return type.getMethod(name);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                return null;
            }
        }
        return null;
    }

    private static MethodHandle field(Class<?> type, String name, Class<?> result) {
        for (Class<?> owner = type; owner != null; owner = owner.getSuperclass()) {
            try {
                Field field = owner.getDeclaredField(name);
                if (Modifier.isStatic(field.getModifiers()) || !field.trySetAccessible()) {
                    return null;
                }
                return LOOKUP.unreflectGetter(field).asType(MethodType.methodType(result, Object.class));
            } catch (NoSuchFieldException failure) {
                // Some versions declare renderTargets in a parent pipeline.
            } catch (IllegalAccessException | RuntimeException | LinkageError failure) {
                return null;
            }
        }
        return null;
    }

    private static Class<?> load(String name, ClassLoader loader) {
        try {
            return Class.forName(name, false, loader);
        } catch (ClassNotFoundException | RuntimeException | LinkageError failure) {
            return null;
        }
    }

    private static void rethrowFatal(Throwable failure) {
        if (failure instanceof Error error && !(failure instanceof LinkageError)) {
            throw error;
        }
    }

    private record PipelineHooks(MethodHandle targets, MethodHandle bindDefault) {}

    private record TargetHooks(DepthReader depth, DepthReader noHand, DepthReader noTranslucents,
                               MethodHandle colorTargets, MethodHandle width, MethodHandle height) {}

    private record DepthReader(MethodHandle directId, MethodHandle texture) {
        static DepthReader resolve(Class<?> type, String name) {
            Method method = findMethod(type, name);
            if (method != null && (method.getReturnType() == int.class || method.getReturnType() == Integer.class)) {
                return new DepthReader(handle(method, false, int.class), null);
            }
            return new DepthReader(null, handle(method, false, Object.class));
        }

        int readTextureId(Object target) {
            if (directId != null) {
                return readInt(directId, target);
            }
            Object value = read(texture, target);
            if (value instanceof Integer id) {
                return id;
            }
            return value == null ? -1 : readInt(TEXTURE_IDS.get(value.getClass()), value);
        }
    }

    private record TargetSize(MethodHandle width, MethodHandle height) {}
}
