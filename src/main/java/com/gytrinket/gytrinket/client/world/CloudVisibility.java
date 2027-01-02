package com.gytrinket.gytrinket.client.world;

import com.gytrinket.gytrinket.blocks.CloudBlock;
import com.gytrinket.gytrinket.client.compat.ShaderModCompat;
import com.gytrinket.gytrinket.gytrinket;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.lwjgl.opengl.GL;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.opengl.GL12C.*;
import static org.lwjgl.opengl.GL13C.*;
import static org.lwjgl.opengl.GL15C.glBindBuffer;
import static org.lwjgl.opengl.GL20C.*;
import static org.lwjgl.opengl.GL21C.GL_PIXEL_UNPACK_BUFFER;
import static org.lwjgl.opengl.GL21C.GL_PIXEL_UNPACK_BUFFER_BINDING;
import static org.lwjgl.opengl.GL30C.*;
import static org.lwjgl.opengl.GL33C.GL_SAMPLER_BINDING;
import static org.lwjgl.opengl.GL33C.glBindSampler;

/** 只读的云团索引。区块本身照常参加半透明排序，不预写场景深度。 */
@EventBusSubscriber(modid = gytrinket.MODID, value = Dist.CLIENT)
public final class CloudVisibility {
    private static final Map<ChunkPos, List<CloudTopology.Section>> LOADED = new HashMap<>();
    private static final Set<ChunkPos> DIRTY = new HashSet<>();
    private static final ResourceLocation[] SPRITES = java.util.stream.Stream.of("cloud", "cloud_tuft", "cloud_veil", "cloud_wisp")
            .map(name -> ResourceLocation.fromNamespaceAndPath(gytrinket.MODID, "block/" + name)).toArray(ResourceLocation[]::new);
    private static final int ROW = CloudTopology.ROW_FLOATS;

    private static CloudTopology.Grid grid;
    private static boolean changed;
    private static int texture, unit = -1, previousTexture, previousSampler;
    private static double cameraX, cameraY, cameraZ;
    private static boolean inLayer;

    private CloudVisibility() {}

    @SubscribeEvent
    public static void loaded(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ClientLevel)) return;
        var chunk = event.getChunk();
        if (LOADED.containsKey(chunk.getPos())) {
            DIRTY.add(chunk.getPos());
            return;
        }
        for (var section : chunk.getSections()) {
            if (hasCloud(section)) {
                DIRTY.add(chunk.getPos());
                return;
            }
        }
    }

    private static boolean hasCloud(LevelChunkSection section) {
        return !section.hasOnlyAir() && section.maybeHas(state -> state.getBlock() instanceof CloudBlock);
    }

    @SubscribeEvent
    public static void unloaded(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ClientLevel)) return;
        var pos = event.getChunk().getPos();
        DIRTY.remove(pos);
        if (LOADED.remove(pos) != null) changed = true;
    }

    @SubscribeEvent
    public static void clear(LevelEvent.Unload event) {
        if (!(event.getLevel() instanceof ClientLevel)) return;
        LOADED.clear();
        DIRTY.clear();
        grid = null;
        changed = inLayer = false;
        if (texture != 0) {
            int old = texture;
            texture = 0;
            if (RenderSystem.isOnRenderThread()) glDeleteTextures(old);
            else RenderSystem.recordRenderCall(() -> glDeleteTextures(old));
        }
    }

    public static void changed(BlockPos pos) {
        DIRTY.add(new ChunkPos(pos));
    }

    public static void begin(double x, double y, double z) {
        var level = Minecraft.getInstance().level;
        inLayer = false;
        if (level == null || ShaderModCompat.isRenderingShadows()) return;
        if (!DIRTY.isEmpty()) {
            for (var pos : DIRTY) rebuild(level, pos);
            DIRTY.clear();
            changed = true;
        }
        // 缩小视距时客户端可能直接替换区块缓存，并不逐个派发卸载事件。
        if (!LOADED.isEmpty() && LOADED.keySet().removeIf(pos -> !level.hasChunk(pos.x, pos.z))) changed = true;
        if (changed) {
            List<CloudTopology.Section> sections = new ArrayList<>();
            LOADED.values().forEach(sections::addAll);
            grid = CloudTopology.build(sections);
            changed = false;
            if (grid != null) upload(grid.data());
        }
        if (grid == null) return;
        cameraX = x;
        cameraY = y;
        cameraZ = z;
        inLayer = true;
    }

    private static void rebuild(ClientLevel level, ChunkPos pos) {
        LOADED.remove(pos);
        var chunk = level.getChunk(pos.x, pos.z, ChunkStatus.FULL, false);
        if (chunk == null) return;
        var sections = chunk.getSections();
        for (int i = 0; i < sections.length; i++) {
            var section = sections[i];
            if (!hasCloud(section)) continue;
            int[] rows = new int[256];
            int occupied = 0;
            for (int row = 0; row < 256; row++) {
                for (int x = 0; x < 16; x++) {
                    if (section.getBlockState(x, row >> 4, row & 15).getBlock() instanceof CloudBlock)
                        rows[row] |= 1 << x;
                }
                occupied |= rows[row];
            }
            if (occupied != 0) {
                LOADED.computeIfAbsent(pos, p -> new ArrayList<>()).add(
                        new CloudTopology.Section(pos.x, chunk.getSectionYFromSectionIndex(i), pos.z, rows));
            }
        }
    }

    private static void upload(float[] data) {
        int height = data.length / ROW;
        if (height == 0 || data.length % ROW != 0 || height > glGetInteger(GL_MAX_TEXTURE_SIZE)) {
            grid = null;
            return;
        }
        int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
        // NativeImage 上传子图后可能保留行宽和起始偏移。云索引是从首元素开始的紧凑数组。
        int buffer = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
        int rowLength = glGetInteger(GL_UNPACK_ROW_LENGTH);
        int skipX = glGetInteger(GL_UNPACK_SKIP_PIXELS);
        int skipY = glGetInteger(GL_UNPACK_SKIP_ROWS);
        int swap = glGetInteger(GL_UNPACK_SWAP_BYTES);
        if (texture == 0) texture = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, texture);
        try {
            // 每行 2048 个 float，字节数可被所有合法的 GL_UNPACK_ALIGNMENT 整除。
            if (buffer != 0) glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
            if (rowLength != 0) glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
            if (skipX != 0) glPixelStorei(GL_UNPACK_SKIP_PIXELS, 0);
            if (skipY != 0) glPixelStorei(GL_UNPACK_SKIP_ROWS, 0);
            if (swap != 0) glPixelStorei(GL_UNPACK_SWAP_BYTES, 0);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, 0);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA32F, CloudTopology.TEXTURE_WIDTH, height,
                    0, GL_RGBA, GL_FLOAT, data);
        } finally {
            if (swap != 0) glPixelStorei(GL_UNPACK_SWAP_BYTES, swap);
            if (skipY != 0) glPixelStorei(GL_UNPACK_SKIP_ROWS, skipY);
            if (skipX != 0) glPixelStorei(GL_UNPACK_SKIP_PIXELS, skipX);
            if (rowLength != 0) glPixelStorei(GL_UNPACK_ROW_LENGTH, rowLength);
            if (buffer != 0) glBindBuffer(GL_PIXEL_UNPACK_BUFFER, buffer);
            glBindTexture(GL_TEXTURE_2D, previous);
        }
    }

    // 在原版或 Sodium 绑定实际地形程序之后才设置附加采样器。
    // 仅借用最后一个合并纹理单元，绘制结束恢复原绑定与采样状态。
    public static void bind() {
        if (!inLayer || unit != -1 || grid == null) return;
        int program = glGetInteger(GL_CURRENT_PROGRAM);
        if (program <= 0) return;
        int cells = glGetUniformLocation(program, "gyCloudCells");
        int size = glGetUniformLocation(program, "gyCloudSize");
        if (cells == -1 || size == -1) return;
        var atlas = Minecraft.getInstance().getTextureAtlas(TextureAtlas.LOCATION_BLOCKS);
        for (int i = 0; i < SPRITES.length; i++) {
            var sprite = atlas.apply(SPRITES[i]);
            // Sodium 对图集 UV 有定点量化，实际归属仍会在方块索引中再次验证。
            float margin = 1.0F / 32768;
            glUniform4f(glGetUniformLocation(program, "gyCloudUv[" + i + "]"),
                    sprite.getU0() - margin, sprite.getV0() - margin, sprite.getU1() + margin, sprite.getV1() + margin);
        }
        glUniform3f(glGetUniformLocation(program, "gyCloudEye"), (float) (cameraX - grid.x()),
                (float) (cameraY - grid.y()), (float) (cameraZ - grid.z()));
        glUniform3i(size, grid.width(), grid.height(), grid.depth());
        int active = glGetInteger(GL_ACTIVE_TEXTURE);
        unit = glGetInteger(GL_MAX_COMBINED_TEXTURE_IMAGE_UNITS) - 1;
        glActiveTexture(GL_TEXTURE0 + unit);
        previousTexture = glGetInteger(GL_TEXTURE_BINDING_2D);
        if (GL.getCapabilities().OpenGL33) {
            previousSampler = glGetInteger(GL_SAMPLER_BINDING);
            if (previousSampler != 0) glBindSampler(unit, 0);
        }
        glBindTexture(GL_TEXTURE_2D, texture);
        glUniform1i(cells, unit);
        glActiveTexture(active);
    }

    public static void end() {
        inLayer = false;
        if (unit == -1) return;
        int program = glGetInteger(GL_CURRENT_PROGRAM);
        if (program > 0) {
            glUniform3i(glGetUniformLocation(program, "gyCloudSize"), 0, 0, 0);
            glUniform1i(glGetUniformLocation(program, "gyCloudCells"), 0);
        }
        int active = glGetInteger(GL_ACTIVE_TEXTURE);
        glActiveTexture(GL_TEXTURE0 + unit);
        glBindTexture(GL_TEXTURE_2D, previousTexture);
        if (previousSampler != 0) glBindSampler(unit, previousSampler);
        glActiveTexture(active);
        unit = -1;
    }
}
