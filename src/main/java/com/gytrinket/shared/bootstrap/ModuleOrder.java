package com.gytrinket.shared.bootstrap;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Validates explicit module dependencies and orders them once at startup. */
public final class ModuleOrder {
    private ModuleOrder() {}

    public static <T> List<T> resolve(List<T> declared, Function<T, String> id, Function<T, Set<String>> requires) {
        Map<String, T> remaining = new LinkedHashMap<>();
        for (T module : declared) {
            String name = id.apply(module);
            if (remaining.putIfAbsent(name, module) != null) {
                throw new IllegalStateException("Duplicate module: " + name);
            }
        }
        remaining.forEach((name, module) -> {
            for (String dependency : requires.apply(module)) {
                if (!remaining.containsKey(dependency)) {
                    throw new IllegalStateException("Module " + name + " requires missing module " + dependency);
                }
            }
        });

        List<T> ordered = new ArrayList<>(declared.size());
        Set<String> started = new HashSet<>();
        while (!remaining.isEmpty()) {
            int before = ordered.size();
            for (var iterator = remaining.entrySet().iterator(); iterator.hasNext();) {
                Map.Entry<String, T> entry = iterator.next();
                if (started.containsAll(requires.apply(entry.getValue()))) {
                    ordered.add(entry.getValue());
                    started.add(entry.getKey());
                    iterator.remove();
                }
            }
            if (ordered.size() == before) {
                throw new IllegalStateException("Module dependency cycle: " + remaining.keySet());
            }
        }
        return List.copyOf(ordered);
    }
}
