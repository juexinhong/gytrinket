import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import org.lwjgl.opengl.GL;

import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.opengl.GL15C.*;
import static org.lwjgl.opengl.GL21C.*;
import static org.lwjgl.opengl.GL30C.GL_R32F;

/** Run in a fresh, hidden OpenGL context. Never supply a short array to an unsafe transfer. */
public final class CloudUploadCheck {
    private static final int WIDTH = 2048, HEIGHT = 87, LENGTH = WIDTH * HEIGHT;
    private static final int[] UNPACK = {
            GL_UNPACK_ROW_LENGTH, GL_UNPACK_SKIP_PIXELS, GL_UNPACK_SKIP_ROWS,
            GL_UNPACK_ALIGNMENT, GL_UNPACK_SWAP_BYTES
    };

    public static void main(String[] args) throws Exception {
        if (!glfwInit()) throw new AssertionError("GLFW initialization failed");
        long window = 0;
        try {
            glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 2);
            glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
            glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GLFW_TRUE);
            window = glfwCreateWindow(16, 16, "Cloud upload check", 0, 0);
            if (window == 0) throw new AssertionError("A desktop OpenGL 3.2 context is required");
            glfwMakeContextCurrent(window);
            GL.createCapabilities();
            verify();
        } finally {
            if (window != 0) glfwDestroyWindow(window);
            glfwTerminate();
        }
    }

    private static void layout(int... state) {
        for (int i = 0; i < state.length; i++) glPixelStorei(UNPACK[i], state[i]);
    }

    private static void verify() throws Exception {
        Class<?> cloud = Class.forName("com.gy_mod.gy_trinket.client.world.CloudVisibility");
        Field texture = cloud.getDeclaredField("texture");
        Method upload = cloud.getDeclaredMethod("upload", float[].class);
        texture.setAccessible(true);
        upload.setAccessible(true);
        if (texture.getInt(null) != 0) throw new AssertionError("Expected an isolated client");

        int control = glGenTextures();
        int pbo = glGenBuffers();
        glBindTexture(GL_TEXTURE_2D, control);
        float[] data = new float[LENGTH];
        for (int i = 0; i < data.length; i++) data[i] = i + 0.25f;
        float[] result = new float[LENGTH];
        try {
            // Observe what the previous layout would have read. The additional
            // rows are ALWAYS allocated, including when the skip exceeds HEIGHT.
            for (int skip : new int[]{18, 36, 72, 90, 108}) {
                float[] padded = Arrays.copyOf(data, LENGTH + skip * WIDTH);
                Arrays.fill(padded, LENGTH, padded.length, -1.0f);
                layout(0, 0, skip, 4, 0);
                glTexImage2D(GL_TEXTURE_2D, 0, GL_R32F, WIDTH, HEIGHT, 0, GL_RED, GL_FLOAT, padded);
                glGetTexImage(GL_TEXTURE_2D, 0, GL_RED, GL_FLOAT, result);
                if (glGetError() != GL_NO_ERROR
                        || !Arrays.equals(padded, skip * WIDTH, padded.length, result, 0, LENGTH))
                    throw new AssertionError("Padded readback failed for " + skip);
                System.out.println("Padded control: skipRows=" + skip + ", endBeyondArrayBytes=" + 4 * skip * WIDTH);
            }

            // Bound the original layout with a short row stride. The real uploader
            // must read tightly packed rows and restore the caller's bindings.
            for (int[] state : new int[][]{
                    {128, 80, 32, 4, 0}, {128, 0, 18, 1, 0}, {128, 0, 108, 8, 0},
                    {128, 80, 32, 8, 1}, {0, 0, 0, 4, 0}
            }) {
                int stride = state[0] == 0 ? WIDTH : state[0];
                if (stride * (state[2] + HEIGHT - 1) + state[1] + WIDTH > LENGTH)
                    throw new AssertionError("Unsafe test layout");
                layout(state);
                int boundBuffer = state[4] == 0 ? 0 : pbo;
                glBindBuffer(GL_PIXEL_UNPACK_BUFFER, boundBuffer);
                data[0] += 1;
                data[LENGTH - 1] -= 1;
                upload.invoke(null, (Object) data);
                if (glGetInteger(GL_TEXTURE_BINDING_2D) != control
                        || glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING) != boundBuffer
                        || !Arrays.equals(Arrays.stream(UNPACK).map(org.lwjgl.opengl.GL11C::glGetInteger).toArray(), state))
                    throw new AssertionError("Leaked unpack state " + Arrays.toString(state));
                glBindTexture(GL_TEXTURE_2D, texture.getInt(null));
                if (glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_WIDTH) != WIDTH
                        || glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_HEIGHT) != HEIGHT)
                    throw new AssertionError("Wrong texture size");
                glGetTexImage(GL_TEXTURE_2D, 0, GL_RED, GL_FLOAT, result);
                glBindTexture(GL_TEXTURE_2D, control);
                if (glGetError() != GL_NO_ERROR || !Arrays.equals(data, result))
                    throw new AssertionError("Mismatch at " + Arrays.mismatch(data, result));
                System.out.println("PASS " + Arrays.toString(state) + " pbo=" + (boundBuffer != 0) + " floats=" + LENGTH);
            }
        } finally {
            glDeleteTextures(control);
            glDeleteTextures(texture.getInt(null));
            glDeleteBuffers(pbo);
        }
    }
}
