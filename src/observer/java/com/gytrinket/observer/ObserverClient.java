package com.gytrinket.observer;

import com.gytrinket.observer.damage.DamageChainPayload;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * 客户端观察工具：
 * <ul>
 *   <li>{@code run/observer_cmd.txt}：逐行执行 {@code cam/shot/fov/hud/tp/cmd/dmg}；</li>
 *   <li>HTTP API（默认 127.0.0.1:25567）：/camera /screenshot /pos /fov /hud /cmd /dmg；</li>
 *   <li>按键 {@code I}：把最近一次受击的完整伤害链打到聊天栏。</li>
 * </ul>
 */
@Mod(value = ObserverMod.MODID, dist = Dist.CLIENT)
public final class ObserverClient {

    /** I 键：打印最近伤害链（可在“按键设置 → Gytrinket 观察者”里改）。 */
    public static final KeyMapping DAMAGE_CHAIN_KEY = new KeyMapping(
            "key.gytrinket_observer.damage_chain",
            KeyConflictContext.UNIVERSAL,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_I,
            "key.categories.gytrinket_observer");

    private static SimpleHttpServer http;
    private static boolean started;
    private static long lastScreenshot;

    public ObserverClient(IEventBus modEventBus, ModContainer modContainer) {
        modEventBus.addListener(ObserverClient::onRegisterKeyMappings);
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, ObserverClient::onTick);
        ObserverMod.LOGGER.info("[observer] client mod initialized");
    }

    private static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(DAMAGE_CHAIN_KEY);
        ObserverMod.LOGGER.info("[observer] key mapping registered: {} ({})",
                DAMAGE_CHAIN_KEY.getName(), DAMAGE_CHAIN_KEY.getTranslatedKeyMessage().getString());
    }

    private static void onTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            return;
        }
        while (DAMAGE_CHAIN_KEY.consumeClick()) {
            requestDamageChain(1);
        }
        if (!started) {
            started = true;
            startHttp(minecraft);
        }
        if (minecraft.player.tickCount % 4 == 0) pollConsole(minecraft);
    }

    /** 请求服务端把最近 n 条伤害链打到聊天栏。 */
    public static void requestDamageChain(int count) {
        try {
            PacketDistributor.sendToServer(new DamageChainPayload(count));
        } catch (Exception exception) {
            ObserverMod.LOGGER.warn("[observer] failed to request damage chain: {}", exception.toString());
        }
    }

    /**
     * 模拟一次按键（自动化用，等价于人按一下 {@code key}）。
     * 例：{@code /keypress?key=i} 就等于按一下 I 键。
     */
    private static String keyPress(String keyName) {
        try {
            InputConstants.Key key = InputConstants.getKey("key.keyboard." + keyName.toLowerCase(java.util.Locale.ROOT));
            KeyMapping.click(key);
            ObserverMod.LOGGER.info("[observer] simulated key press {}", key.getName());
            return "{\"key\":\"" + SimpleHttpServer.escape(key.getName()) + "\"}";
        } catch (Exception exception) {
            throw new IllegalArgumentException("bad key name: " + keyName);
        }
    }

    private static synchronized void startHttp(Minecraft minecraft) {
        if (http != null) {
            return;
        }
        int port = Integer.getInteger("observer.client.http.port", 25567);
        Map<String, SimpleHttpServer.Handler> routes = new HashMap<>();
        routes.put("/pos", (query, body) -> SimpleHttpServer.Response.json(onClient(minecraft, () -> posJson(minecraft))));
        routes.put("/camera", (query, body) -> SimpleHttpServer.Response.json(onClient(minecraft, () -> camera(minecraft, query))));
        routes.put("/lookat", (query, body) -> SimpleHttpServer.Response.json(onClient(minecraft, () -> lookAt(minecraft, query))));
        routes.put("/snap", (query, body) -> SimpleHttpServer.Response.json(snap(minecraft, query)));
        routes.put("/screenshot", (query, body) -> SimpleHttpServer.Response.json(screenshot(minecraft, query.getOrDefault("name", "obs_" + System.currentTimeMillis()))));
        routes.put("/fov", (query, body) -> SimpleHttpServer.Response.json(onClient(minecraft, () -> fov(minecraft, query))));
        routes.put("/hud", (query, body) -> SimpleHttpServer.Response.json(onClient(minecraft, () -> hud(minecraft, query))));
        routes.put("/cmd", (query, body) -> SimpleHttpServer.Response.json(onClient(minecraft, () -> clientCommand(minecraft, query, body))));
        routes.put("/hand", (query, body) -> SimpleHttpServer.Response.json(onClient(minecraft, () -> hand(minecraft, query))));
        routes.put("/reload", (query, body) -> SimpleHttpServer.Response.json(onClient(minecraft, () -> reload(minecraft))));
        routes.put("/quit", (query, body) -> SimpleHttpServer.Response.jsonAfterSend(
                "{\"quitRequested\":true}", () -> minecraft.execute(minecraft::stop)));
        routes.put("/respawn", (query, body) -> SimpleHttpServer.Response.json(onClient(minecraft, () -> {
            if (minecraft.player == null || !minecraft.player.isDeadOrDying()) {
                return "{\"requested\":false}";
            }
            // LocalPlayer.respawn sends the normal PERFORM_RESPAWN client command packet.
            minecraft.player.respawn();
            minecraft.setScreen(null);
            return "{\"requested\":true}";
        })));
        routes.put("/renderdistance", (query, body) -> SimpleHttpServer.Response.json(onClient(minecraft, () -> renderDistance(minecraft, query))));
        routes.put("/fps", (query, body) -> SimpleHttpServer.Response.json("{\"fps\":" + Minecraft.getInstance().getFps() + "}"));
        routes.put("/dmg", (query, body) -> SimpleHttpServer.Response.json(onClient(minecraft, () -> {
            int count = Integer.parseInt(query.getOrDefault("count", "1"));
            requestDamageChain(count);
            return "{\"requested\":" + count + "}";
        })));
        routes.put("/keypress", (query, body) -> SimpleHttpServer.Response.json(onClient(minecraft, () ->
                keyPress(query.getOrDefault("key", "i")))));
        try {
            http = new SimpleHttpServer(port, routes);
        } catch (Exception exception) {
            ObserverMod.LOGGER.error("[observer] failed to start client HTTP server", exception);
        }
    }

    private static <T> T onClient(Minecraft minecraft, Supplier<T> task) {
        CompletableFuture<T> future = new CompletableFuture<>();
        minecraft.execute(() -> {
            try {
                future.complete(task.get());
            } catch (Throwable throwable) {
                future.completeExceptionally(throwable);
            }
        });
        try {
            return future.get(15, TimeUnit.SECONDS);
        } catch (Exception exception) {
            throw new RuntimeException(exception);
        }
    }

    private static void pollConsole(Minecraft minecraft) {
        Path file = minecraft.gameDirectory.toPath().resolve("observer_cmd.txt");
        if (!Files.exists(file)) {
            return;
        }
        List<String> lines;
        try {
            lines = Files.readAllLines(file);
            Files.deleteIfExists(file);
        } catch (Exception exception) {
            return;
        }
        for (String line : lines) {
            String command = line.trim();
            if (!command.isEmpty() && !command.startsWith("#")) {
                execute(minecraft, command);
            }
        }
    }

    private static void execute(Minecraft minecraft, String line) {
        String[] parts = line.split("\\s+");
        try {
            switch (parts[0]) {
                case "cam" -> {
                    double x = Double.parseDouble(parts[1]);
                    double y = Double.parseDouble(parts[2]);
                    double z = Double.parseDouble(parts[3]);
                    float yaw = Float.parseFloat(parts[4]);
                    float pitch = Float.parseFloat(parts[5]);
                    setCamera(minecraft, x, y, z, yaw, pitch);
                }
                case "tp" -> {
                    double x = Double.parseDouble(parts[1]);
                    double y = Double.parseDouble(parts[2]);
                    double z = Double.parseDouble(parts[3]);
                    setCamera(minecraft, x, y, z, minecraft.player.getYRot(), minecraft.player.getXRot());
                }
                case "shot" -> screenshotNow(minecraft, parts.length > 1 ? parts[1] : "shot");
                case "fov" -> minecraft.options.fov().set((int) Float.parseFloat(parts[1]));
                case "hud" -> minecraft.options.hideGui = parts.length > 1 && parts[1].equalsIgnoreCase("off");
                case "hand" -> minecraft.gameRenderer.setRenderHand(parts.length > 1 && parts[1].equalsIgnoreCase("on"));
                case "reload" -> reload(minecraft);
                case "dmg" -> requestDamageChain(parts.length > 1 ? Integer.parseInt(parts[1]) : 1);
                case "cmd" -> minecraft.player.connection.sendCommand(line.substring(4).trim());
                default -> ObserverMod.LOGGER.warn("[observer] unknown console command: {}", line);
            }
        } catch (Exception exception) {
            ObserverMod.LOGGER.warn("[observer] console command failed: {} ({})", line, exception.toString());
        }
    }

    private static void setCamera(Minecraft minecraft, double x, double y, double z, float yaw, float pitch) {
        minecraft.options.pauseOnLostFocus = false;
        if (minecraft.screen != null) {
            minecraft.setScreen(null);
        }
        minecraft.player.getAbilities().mayfly = true;
        minecraft.player.getAbilities().flying = true;
        minecraft.player.getAbilities().instabuild = true;
        minecraft.player.onUpdateAbilities();
        minecraft.player.setPos(x, y, z);
        minecraft.player.setYRot(yaw);
        minecraft.player.setXRot(pitch);
        minecraft.player.setOldPosAndRot();
        ObserverMod.LOGGER.info("[observer] camera {} {} {} {} {}", x, y, z, yaw, pitch);
    }

    private static void screenshotNow(Minecraft minecraft, String name) {
        Screenshot.grab(minecraft.gameDirectory, name + ".png", minecraft.getMainRenderTarget(), component -> {
        });
    }

    private static String screenshot(Minecraft minecraft, String name) {
        CompletableFuture<String> future = new CompletableFuture<>();
        String safeName = name.replaceAll("[^a-zA-Z0-9_.-]", "_");
        minecraft.execute(() -> {
            try {
                Screenshot.grab(minecraft.gameDirectory, safeName + ".png", minecraft.getMainRenderTarget(),
                        component -> future.complete(new File(minecraft.gameDirectory, "screenshots/" + safeName + ".png").getAbsolutePath()));
            } catch (Throwable throwable) {
                future.completeExceptionally(throwable);
            }
        });
        try {
            String path = future.get(15, TimeUnit.SECONDS);
            lastScreenshot = System.currentTimeMillis();
            return "{\"path\":\"" + SimpleHttpServer.escape(path) + "\",\"name\":\"" + SimpleHttpServer.escape(safeName) + "\"}";
        } catch (Exception exception) {
            throw new RuntimeException("screenshot failed: " + exception);
        }
    }

    private static String posJson(Minecraft minecraft) {
        var player = minecraft.player;
        return "{\"dimension\":\"" + SimpleHttpServer.escape(player.level().dimension().location().toString())
                + "\",\"x\":" + player.getX() + ",\"y\":" + player.getY() + ",\"z\":" + player.getZ()
                + ",\"yaw\":" + player.getYRot() + ",\"pitch\":" + player.getXRot()
                + ",\"fov\":" + minecraft.options.fov().get()
                + ",\"hud\":" + !minecraft.options.hideGui + "}";
    }

    private static String camera(Minecraft minecraft, Map<String, String> query) {
        double x = Double.parseDouble(query.getOrDefault("x", String.valueOf(minecraft.player.getX())));
        double y = Double.parseDouble(query.getOrDefault("y", String.valueOf(minecraft.player.getY())));
        double z = Double.parseDouble(query.getOrDefault("z", String.valueOf(minecraft.player.getZ())));
        float yaw = Float.parseFloat(query.getOrDefault("yaw", String.valueOf(minecraft.player.getYRot())));
        float pitch = Float.parseFloat(query.getOrDefault("pitch", String.valueOf(minecraft.player.getXRot())));
        setCamera(minecraft, x, y, z, yaw, pitch);
        return "{\"ok\":true}";
    }

    /** 将镜头移动到 (x,y,z) 并自动计算朝向对准目标点 (tx,ty,tz)，同时可选设置 fov/hud/hand。 */
    private static String lookAt(Minecraft minecraft, Map<String, String> query) {
        double x = Double.parseDouble(query.getOrDefault("x", String.valueOf(minecraft.player.getX())));
        double y = Double.parseDouble(query.getOrDefault("y", String.valueOf(minecraft.player.getY())));
        double z = Double.parseDouble(query.getOrDefault("z", String.valueOf(minecraft.player.getZ())));
        double tx = Double.parseDouble(query.getOrDefault("tx", "0"));
        double ty = Double.parseDouble(query.getOrDefault("ty", String.valueOf(y)));
        double tz = Double.parseDouble(query.getOrDefault("tz", "0"));
        double eyeY = y + minecraft.player.getEyeHeight();
        double dx = tx - x;
        double dy = ty - eyeY;
        double dz = tz - z;
        double horiz = Math.hypot(dx, dz);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(-Math.atan2(dy, Math.max(1.0E-5, horiz)));
        setCamera(minecraft, x, y, z, yaw, pitch);
        if (query.containsKey("fov")) {
            minecraft.options.fov().set(Integer.parseInt(query.get("fov")));
        }
        if (query.containsKey("hud")) {
            String v = query.get("hud");
            minecraft.options.hideGui = v.equalsIgnoreCase("off") || v.equalsIgnoreCase("false") || v.equalsIgnoreCase("hidden");
        }
        if (query.containsKey("hand")) {
            String v = query.get("hand");
            boolean hide = v.equalsIgnoreCase("off") || v.equalsIgnoreCase("false") || v.equalsIgnoreCase("hidden");
            minecraft.gameRenderer.setRenderHand(!hide);
        }
        return "{\"ok\":true,\"x\":" + x + ",\"y\":" + y + ",\"z\":" + z
                + ",\"tx\":" + tx + ",\"ty\":" + ty + ",\"tz\":" + tz
                + ",\"yaw\":" + yaw + ",\"pitch\":" + pitch + "}";
    }

    /** 一步到位：对准目标点 -> 等待数帧渲染稳定 -> 截屏返回完整路径。 */
    private static String snap(Minecraft minecraft, Map<String, String> query) {
        Map<String, String> lookQuery = new HashMap<>(query);
        lookQuery.putIfAbsent("hud", "off");
        lookQuery.putIfAbsent("hand", "off");
        onClient(minecraft, () -> lookAt(minecraft, lookQuery));
        int waitMs = Math.max(0, Math.min(5000, Integer.parseInt(query.getOrDefault("waitMs", "350"))));
        if (waitMs > 0) {
            try {
                Thread.sleep(waitMs);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        String name = query.getOrDefault("name", "snap_" + System.currentTimeMillis());
        return screenshot(minecraft, name);
    }

    private static String fov(Minecraft minecraft, Map<String, String> query) {
        int value = Integer.parseInt(query.getOrDefault("value", "70"));
        minecraft.options.fov().set(value);
        return "{\"fov\":" + minecraft.options.fov().get() + "}";
    }

    private static String hand(Minecraft minecraft, Map<String, String> query) {
        boolean hidden = Boolean.parseBoolean(query.getOrDefault("hidden", "true"));
        minecraft.gameRenderer.setRenderHand(!hidden);
        return "{\"hidden\":" + hidden + "}";
    }

    private static String hud(Minecraft minecraft, Map<String, String> query) {
        boolean hidden = Boolean.parseBoolean(query.getOrDefault("hidden", "true"));
        minecraft.options.hideGui = hidden;
        return "{\"hidden\":" + hidden + "}";
    }

    private static String reload(Minecraft minecraft) {
        minecraft.reloadResourcePacks();
        ObserverMod.LOGGER.info("[observer] resource reload requested");
        return "{\"reloading\":true}";
    }

    private static String renderDistance(Minecraft minecraft, Map<String, String> query) {
        int value = Integer.parseInt(query.getOrDefault("value", "32"));
        minecraft.options.renderDistance().set(value);
        minecraft.options.save();
        ObserverMod.LOGGER.info("[observer] render distance set to {}", value);
        return "{\"renderDistance\":" + minecraft.options.renderDistance().get() + "}";
    }

    private static String clientCommand(Minecraft minecraft, Map<String, String> query, String body) {
        String command = query.get("cmd");
        if (command == null || command.isEmpty()) {
            command = body == null ? "" : body.trim();
        }
        if (command.isEmpty()) {
            throw new IllegalArgumentException("missing command");
        }
        minecraft.player.connection.sendCommand(command.startsWith("/") ? command.substring(1) : command);
        return "{\"ok\":true,\"command\":\"" + SimpleHttpServer.escape(command) + "\"}";
    }
}
