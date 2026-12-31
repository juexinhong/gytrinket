package com.gytrinket.gytrinket.observer.damage;

import net.minecraftforge.fml.ModList;
import net.minecraftforge.forgespi.language.IModFileInfo;
import net.minecraftforge.forgespi.language.IModInfo;
import net.minecraftforge.forgespi.language.ModFileScanData;
import net.minecraftforge.forgespi.locating.IModFile;

import java.security.CodeSource;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 把「类 / 监听器 / 调用栈」翻译成「哪个模组」。
 * <p>
 * 三层解析，任一层成功即返回：
 * <ol>
 *   <li>FML 的 mod 扫描结果（{@link ModFileScanData#getClasses()}），开发环境和正式环境都准；</li>
 *   <li>类的 code source jar 名对 mod 文件名；</li>
 *   <li>包名前缀（扫描结果里的前两段包名 → modId），兜底用。</li>
 * </ol>
 * 原生类统一显示为 {@code minecraft} / {@code neoforge}，方便一眼区分“原版干的”还是“模组干的”。
 */
public final class ModNames {

    private static final String OBSERVER_MODID = "gytrinket_observer";

    private static final Pattern FQCN = Pattern.compile("(?:[a-zA-Z_$][\\w$]*\\.)+[a-zA-Z_$][\\w$]*");
    private static final Pattern BRACKETED = Pattern.compile("\\[([A-Za-z_$][\\w$]*)]");

    private static final Map<String, String> CACHE = new ConcurrentHashMap<>();
    private static final StackWalker WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

    private static volatile Map<String, String> classIndex;
    private static volatile Map<String, String> prefixIndex;
    private static volatile Map<String, String> fileIndex;
    private static volatile boolean indexReady;

    private ModNames() {
    }

    /** 启动时预热（避免第一次受击时卡一下）。 */
    public static void warmUp() {
        Thread thread = new Thread(() -> {
            try {
                ensureIndex();
            } catch (Throwable ignored) {
            }
        }, "observer-modnames");
        thread.setDaemon(true);
        thread.start();
    }

    // ------------------------------------------------------------------ 监听器

    /** 监听器归属的 modId。 */
    public static String ofListener(Object listener) {
        String text = safeToString(listener);
        String fqcn = firstClassName(text);
        return fqcn == null ? "?" : ofClassName(fqcn);
    }

    /** 监听器的人类可读标识：{@code Bar.onHurt @NORMAL}。 */
    public static String listenerDetail(Object listener) {
        String text = safeToString(listener);
        String fqcn = firstClassName(text);
        StringBuilder out = new StringBuilder();
        if (fqcn != null) {
            out.append(simpleName(fqcn));
            String method = firstMethodName(text, fqcn);
            if (method != null) {
                out.append('.').append(method);
            }
        } else {
            out.append(text.length() > 48 ? text.substring(0, 48) : text);
        }
        String priority = priorityOf(listener);
        if (priority != null) {
            out.append(" @").append(priority);
        }
        return out.toString();
    }

    private static String priorityOf(Object listener) {
        try {
            if (listener instanceof net.minecraftforge.eventbus.ASMEventHandler subscribe) {
                return subscribe.getPriority().name();
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    // ------------------------------------------------------------------ 调用栈

    /**
     * 当前代码的“谁调用的”——跳过观察者自己、事件总线、java 框架和给定的方法名，
     * 取第一个真正的调用方。返回形如 {@code minecraft·Mob.doHurtTarget}。
     */
    public static String caller(String... skipMethods) {
        try {
            return WALKER.walk(frames -> frames
                    .filter(frame -> !skipFrame(frame.getClassName(), frame.getMethodName(), skipMethods))
                    .limit(3)
                    .map(frame -> ofClassName(frame.getClassName()) + "·"
                            + simpleName(frame.getClassName()) + "." + frame.getMethodName())
                    .reduce((left, right) -> left + " ← " + right)
                    .orElse("?"));
        } catch (Throwable throwable) {
            return "?";
        }
    }

    private static boolean skipFrame(String className, String methodName, String[] skipMethods) {
        if (className.startsWith("com.gytrinket.gytrinket.observer")
                || className.startsWith("net.minecraftforge.eventbus")
                || className.startsWith("net.minecraftforge.common.ForgeHooks")
                || className.startsWith("java.")
                || className.startsWith("jdk.")
                || className.startsWith("sun.")) {
            return true;
        }
        // mixin 注入生成的合成方法（handler$xxx$mod$method）不是真正的调用方
        if (methodName.startsWith("handler$") || methodName.contains("$observer$")
                || methodName.startsWith("redirect$") || methodName.startsWith("wrapOperation$")) {
            return true;
        }
        for (String skip : skipMethods) {
            int dot = skip.lastIndexOf('.');
            String owner = dot < 0 ? skip : skip.substring(0, dot);
            String method = dot < 0 ? "" : skip.substring(dot + 1);
            if (className.equals(owner) && methodName.equals(method)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ 类 → mod

    public static String ofClass(Class<?> type) {
        return type == null ? "?" : ofClassName(type.getName());
    }

    public static String ofClassName(String fqcn) {
        if (fqcn == null || fqcn.isEmpty()) {
            return "?";
        }
        String key = normalize(fqcn);
        String cached = CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        String mod;
        try {
            mod = resolve(key);
        } catch (Throwable throwable) {
            mod = "?";
        }
        CACHE.put(key, mod);
        return mod;
    }

    private static String resolve(String fqcn) {
        if (fqcn.startsWith("net.minecraft.") || fqcn.startsWith("com.mojang.")) {
            return "minecraft";
        }
        if (fqcn.startsWith("net.neoforged.") || fqcn.startsWith("cpw.mods.") || fqcn.startsWith("net.minecraftforge.")) {
            return "neoforge";
        }
        if (fqcn.startsWith("com.gytrinket.gytrinket.observer")) {
            return OBSERVER_MODID;
        }
        if (fqcn.startsWith("com.llamalad7.") || fqcn.startsWith("org.spongepowered.") || fqcn.startsWith("org.objectweb.")) {
            return "library";
        }
        Map<String, String> index = ensureIndex();
        if (index != null) {
            String exact = index.get(fqcn);
            if (exact != null) {
                return exact;
            }
        }
        String fromSource = fromCodeSource(fqcn);
        if (fromSource != null) {
            return fromSource;
        }
        Map<String, String> prefixes = prefixIndex;
        if (prefixes != null) {
            String prefix = packagePrefix(fqcn);
            String guess = prefixes.get(prefix);
            if (guess != null) {
                return guess + "?";
            }
        }
        return "?";
    }

    private static String fromCodeSource(String fqcn) {
        try {
            Class<?> type = Class.forName(fqcn, false, ModNames.class.getClassLoader());
            CodeSource source = type.getProtectionDomain().getCodeSource();
            if (source == null || source.getLocation() == null) {
                return null;
            }
            String path = source.getLocation().getPath();
            int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
            String fileName = slash < 0 ? path : path.substring(slash + 1);
            Map<String, String> files = ensureIndex() == null ? null : fileIndex;
            if (files == null) {
                return null;
            }
            String direct = files.get(fileName);
            if (direct != null) {
                return direct;
            }
            for (Map.Entry<String, String> entry : files.entrySet()) {
                String modId = entry.getValue();
                if (modId != null && !modId.isEmpty() && fileName.toLowerCase(java.util.Locale.ROOT).contains(modId.toLowerCase(java.util.Locale.ROOT))) {
                    return entry.getValue();
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    // ------------------------------------------------------------------ 索引

    private static Map<String, String> ensureIndex() {
        if (indexReady) {
            return classIndex;
        }
        synchronized (ModNames.class) {
            if (indexReady) {
                return classIndex;
            }
            Map<String, String> classes = new HashMap<>();
            Map<String, String> prefixes = new LinkedHashMap<>();
            Map<String, String> files = new HashMap<>();
            try {
                for (IModInfo info : ModList.get().getMods()) {
                    String modId = info.getModId();
                    IModFileInfo owning = info.getOwningFile();
                    if (owning == null) {
                        continue;
                    }
                    IModFile file = owning.getFile();
                    if (file != null) {
                        try {
                            String name = file.getFilePath().getFileName().toString();
                            files.put(name, modId);
                        } catch (Throwable ignored) {
                        }
                        try {
                            ModFileScanData scan = file.getScanResult();
                            if (scan != null) {
                                Set<ModFileScanData.ClassData> scanned = scan.getClasses();
                                if (scanned != null) {
                                    for (ModFileScanData.ClassData data : scanned) {
                                        String name = data.clazz().getClassName();
                                        classes.putIfAbsent(name, modId);
                                    }
                                }
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                }
                for (String name : classes.keySet()) {
                    prefixes.putIfAbsent(packagePrefix(name), classes.get(name));
                }
            } catch (Throwable ignored) {
            }
            classIndex = classes;
            prefixIndex = prefixes;
            fileIndex = files;
            indexReady = true;
            return classes;
        }
    }

    /** {@code /dmgchain status} 用：索引有多少类、覆盖多少 mod。 */
    public static String indexStatus() {
        Map<String, String> index = ensureIndex();
        if (index == null || index.isEmpty()) {
            return "未建立（mod 扫描结果为空，只能靠 jar 名/包名猜）";
        }
        long mods = index.values().stream().distinct().count();
        return index.size() + " 个类 / " + mods + " 个 mod";
    }

    // ------------------------------------------------------------------ 文本工具

    private static String normalize(String fqcn) {
        String key = fqcn.trim();
        int lambda = key.indexOf("$$Lambda");
        if (lambda > 0) {
            key = key.substring(0, lambda);
        }
        int slash = key.indexOf('/');
        if (slash > 0) {
            key = key.substring(0, slash);
        }
        int at = key.indexOf('@');
        if (at > 0) {
            key = key.substring(0, at);
        }
        return key;
    }

    private static String packagePrefix(String fqcn) {
        int first = fqcn.indexOf('.');
        if (first < 0) {
            return fqcn;
        }
        int second = fqcn.indexOf('.', first + 1);
        if (second < 0) {
            return fqcn.substring(0, first);
        }
        return fqcn.substring(0, second);
    }

    static String simpleName(String fqcn) {
        String key = normalize(fqcn);
        int last = Math.max(key.lastIndexOf('.'), key.lastIndexOf('$'));
        return last < 0 ? key : key.substring(last + 1);
    }

    static String firstClassName(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        Matcher matcher = FQCN.matcher(text);
        while (matcher.find()) {
            String candidate = matcher.group();
            if (candidate.startsWith("net.minecraft")
                    || candidate.startsWith("net.neoforged")
                    || candidate.startsWith("com.gytrinket")
                    || candidate.contains(".")) {
                return candidate;
            }
        }
        return null;
    }

    private static String firstMethodName(String text, String fqcn) {
        if (text == null || fqcn == null) {
            return null;
        }
        int index = text.indexOf(fqcn);
        if (index < 0) {
            return null;
        }
        String rest = text.substring(index + fqcn.length()).trim();
        if (rest.isEmpty()) {
            return null;
        }
        int paren = rest.indexOf('(');
        String token = paren < 0 ? rest : rest.substring(0, paren);
        token = token.trim();
        if (token.isEmpty() || token.contains(" ")) {
            int space = token.indexOf(' ');
            if (space > 0) {
                token = token.substring(0, space);
            }
        }
        if (token.isEmpty() || !Character.isJavaIdentifierStart(token.charAt(0))) {
            return null;
        }
        for (int i = 1; i < token.length(); i++) {
            if (!Character.isJavaIdentifierPart(token.charAt(i)) && token.charAt(i) != '<' && token.charAt(i) != '>') {
                return token.substring(0, i);
            }
        }
        return token;
    }

    private static String safeToString(Object value) {
        try {
            return String.valueOf(value);
        } catch (Throwable throwable) {
            return "?";
        }
    }
}
