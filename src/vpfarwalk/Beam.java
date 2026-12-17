package vpfarwalk;

import java.lang.reflect.Field;

import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;
import viewpoint.render.FrameContext;
import viewpoint.render.GroundDraws;
import viewpoint.render.Panini;
import viewpoint.render.SceneData;

/**
 * Thin lines standing on Walk To spots, so they can be found from far away: a blinking
 * green one on the destination of the walk under way, and a steady gold one on the
 * square the open Walk To cursor is aiming at.
 *
 * Drawn on the finished picture right after Viewpoint's own ground marks, the way its
 * bullet tracers are: in screen space, a few pixels wide at least however far it is,
 * and tested against the scene's depth so walls in front only let a faint ghost through.
 *
 * The game thread hands the spots over in {@link #at} and {@link #aim}; the render thread draws them.
 */
public final class Beam {
    /** Heights above the ground, in Viewpoint's units (one floor is 2.449): line foot, line top. */
    static final float FOOT = 0.05f, BEAM_TOP = 23f;
    /** Half width of the line in tiles, and the least half width in pixels. */
    static final float BEAM_HALF = 0.05f, BEAM_PIXELS = 2.25f;
    /** How strongly the beams show, and how much of that is left behind something solid. */
    static final float OPACITY = 0.5f, AIM_OPACITY = 0.45f, HIDDEN = 0.35f;
    /** The game's "good" highlight green, used until Viewpoint's own copy can be read. */
    static final float[] GREEN = { 0.2f, 1f, 0.2f };
    /** The aiming beam's colour, unlike the destination's so the two can be told apart. */
    static final float[] GOLD = { 1f, 0.8f, 0.2f };
    /** Forget a spot the game thread has not repeated for this long (it left the view). */
    static final long STALE_NANOS = 1_000_000_000L;
    static final int UNIT = 7;

    /** Where to stand the beam, in Viewpoint's scene axes before the frame's origin is taken off. */
    private record Spot(double x, double up, double z, long at) {}

    private static volatile Spot spot, aimed;
    private static boolean failed, ready;
    private static int program, vao;
    private static int uViewProjection, uBase, uSizes, uWidths, uPixel, uFocal, uPanini, uPaniniTan,
            uDepth, uDepthOn, uViewport, uColour;
    private static Field drawFbo, viewport, plainViewProjection, buildColours;
    private static Field paniniD, paniniHalfX, paniniHalfY, paniniTanX, paniniTanY;
    private static final float[] matrix = new float[16];

    private Beam() {}

    /** Game thread, each view frame: the tile the walk heads for, and its ground lift. */
    static void at(int x, int y, int z, double lift) {
        spot = spot(x, y, z, lift);
    }

    /** Game thread: no walk to show. */
    static void clear() {
        spot = null;
    }

    /** Game thread, while Walk To is open: the square it aims at, and its ground lift. */
    static void aim(int x, int y, int z, double lift) {
        aimed = spot(x, y, z, lift);
    }

    /** Game thread: Walk To is not open, or aims at nothing. */
    static void clearAim() {
        aimed = null;
    }

    /** Any thread: whether the open Walk To cursor is aiming at a square right now. */
    static boolean aiming() {
        Spot a = aimed;
        return a != null && System.nanoTime() - a.at <= STALE_NANOS;
    }

    private static Spot spot(int x, int y, int z, double lift) {
        return new Spot(-(x + 0.5), z * FarWalk.LEVEL + lift, -(y + 0.5), System.nanoTime());
    }

    /** Render thread, after GroundOverlay.draw(frame, depth, ...). */
    public static void draw(FrameContext frame, int depth) {
        if (failed || frame == null || frame.scene == null) return;
        long now = System.nanoTime();
        Spot s = spot, a = aimed;
        if (s != null && now - s.at > STALE_NANOS) s = null;
        if (a != null && now - a.at > STALE_NANOS) a = null;
        if (s == null && a == null) return;
        try {
            if (!ready) start();
            render(frame, depth, s, a);
        } catch (Throwable t) {
            failed = true;
            System.out.println("[ViewpointFarWalk] destination beam turned off after an error: " + t);
            t.printStackTrace(System.out);
        }
    }

    private static void render(FrameContext frame, int depth, Spot s, Spot a) throws ReflectiveOperationException {
        SceneData scene = frame.scene;
        int[] vp = (int[]) viewport.get(frame);
        if (vp == null || vp[2] <= 0 || vp[3] <= 0) return;
        ((Matrix4f) plainViewProjection.get(frame)).get(matrix);
        float focal = frame.jitteredProjection.m11() * 0.5f * vp[3];
        float[] green = GREEN;
        if (scene.groundDraws != null && buildColours.get(scene.groundDraws) instanceof float[] c && c.length >= 3) {
            green = c;
        }
        long now = System.nanoTime();
        double phase = (now % (2 * FarWalk.BLINK_NANOS)) / (double) (2 * FarWalk.BLINK_NANOS);
        float pulse = (float) (0.75 + 0.25 * Math.cos(phase * 2 * Math.PI));

        int oldProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int oldVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        int oldDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int oldUnit = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT
                | GL11.GL_VIEWPORT_BIT | GL11.GL_SCISSOR_BIT | GL11.GL_POLYGON_BIT);
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + UNIT);
        int oldTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int oldSampler = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
        try {
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFbo.getInt(frame));
            GL11.glViewport(vp[0], vp[1], vp[2], vp[3]);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(false);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_BLEND);
            GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ZERO, GL11.GL_ONE);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, depth);
            GL33.glBindSampler(UNIT, 0);

            GL20.glUseProgram(program);
            GL20.glUniformMatrix4fv(uViewProjection, false, matrix);
            GL20.glUniform3f(uSizes, FOOT, FOOT, BEAM_TOP);
            GL20.glUniform4f(uWidths, 0, 0, BEAM_HALF, BEAM_PIXELS);
            GL20.glUniform2f(uPixel, 2f / vp[2], 2f / vp[3]);
            GL20.glUniform1f(uFocal, focal);
            panini(frame.panini);
            GL20.glUniform1i(uDepth, UNIT);
            GL20.glUniform1f(uDepthOn, depth != 0 ? 1f : 0f);
            GL20.glUniform4f(uViewport, vp[0], vp[1], vp[2], vp[3]);
            GL30.glBindVertexArray(vao);
            if (a != null) line(scene, a, GOLD, AIM_OPACITY);
            if (s != null) line(scene, s, green, OPACITY * pulse);
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, oldTexture);
            GL33.glBindSampler(UNIT, oldSampler);
            GL13.glActiveTexture(oldUnit);
            GL30.glBindVertexArray(oldVao);
            GL20.glUseProgram(oldProgram);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, oldDraw);
            GL11.glPopAttrib();
        }
    }

    /** One beam: the line only (piece 1 of the shader), no arrowhead. */
    private static void line(SceneData scene, Spot s, float[] colour, float alpha) {
        GL20.glUniform3f(uBase, (float) (s.x - scene.originX), (float) (s.up - scene.originY),
                (float) (s.z - scene.originZ));
        GL20.glUniform4f(uColour, colour[0], colour[1], colour[2], alpha);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 6, 6);
    }

    /** Viewpoint's optional panini lens: bend the beam the way the rest of the picture is bent. */
    private static void panini(Panini p) throws ReflectiveOperationException {
        if (p == null) {
            GL20.glUniform3f(uPanini, 0, 1, 1);
            GL20.glUniform2f(uPaniniTan, 1, 1);
            return;
        }
        GL20.glUniform3f(uPanini, (float) paniniD.getDouble(p), (float) paniniHalfX.getDouble(p),
                (float) paniniHalfY.getDouble(p));
        GL20.glUniform2f(uPaniniTan, (float) paniniTanX.getDouble(p), (float) paniniTanY.getDouble(p));
    }

    private static void start() throws ReflectiveOperationException {
        drawFbo = field(FrameContext.class, "outputDrawFbo");
        viewport = field(FrameContext.class, "viewport");
        plainViewProjection = field(FrameContext.class, "plainViewProjection");
        buildColours = field(GroundDraws.class, "buildColours");
        paniniD = field(Panini.class, "d");
        paniniHalfX = field(Panini.class, "halfX");
        paniniHalfY = field(Panini.class, "halfY");
        paniniTanX = field(Panini.class, "tanX");
        paniniTanY = field(Panini.class, "tanY");

        int vert = shader(GL20.GL_VERTEX_SHADER, VERT), frag = shader(GL20.GL_FRAGMENT_SHADER, FRAG);
        int p = GL20.glCreateProgram();
        GL20.glAttachShader(p, vert);
        GL20.glAttachShader(p, frag);
        GL20.glLinkProgram(p);
        GL20.glDeleteShader(vert);
        GL20.glDeleteShader(frag);
        if (GL20.glGetProgrami(p, GL20.GL_LINK_STATUS) == 0) {
            String log = GL20.glGetProgramInfoLog(p);
            GL20.glDeleteProgram(p);
            throw new IllegalStateException("beam shader did not link: " + log);
        }
        program = p;
        uViewProjection = GL20.glGetUniformLocation(p, "uViewProjection");
        uBase = GL20.glGetUniformLocation(p, "uBase");
        uSizes = GL20.glGetUniformLocation(p, "uSizes");
        uWidths = GL20.glGetUniformLocation(p, "uWidths");
        uPixel = GL20.glGetUniformLocation(p, "uPixel");
        uFocal = GL20.glGetUniformLocation(p, "uFocal");
        uPanini = GL20.glGetUniformLocation(p, "uPanini");
        uPaniniTan = GL20.glGetUniformLocation(p, "uPaniniTan");
        uDepth = GL20.glGetUniformLocation(p, "uDepth");
        uDepthOn = GL20.glGetUniformLocation(p, "uDepthOn");
        uViewport = GL20.glGetUniformLocation(p, "uViewport");
        uColour = GL20.glGetUniformLocation(p, "uColour");
        vao = GL30.glGenVertexArrays();
        ready = true;
        System.out.println("[ViewpointFarWalk] destination beam ready");
    }

    private static int shader(int type, String source) {
        int s = GL20.glCreateShader(type);
        GL20.glShaderSource(s, source);
        GL20.glCompileShader(s);
        if (GL20.glGetShaderi(s, GL20.GL_COMPILE_STATUS) == 0) {
            String log = GL20.glGetShaderInfoLog(s);
            GL20.glDeleteShader(s);
            throw new IllegalStateException("beam shader did not compile: " + log);
        }
        return s;
    }

    private static Field field(Class<?> owner, String name) throws NoSuchFieldException {
        Field f = owner.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static final String PANINI = """
            uniform vec3 uPanini;
            uniform vec2 uPaniniTan;
            vec2 paniniFrame(vec2 uv) {
              float d = uPanini.x;
              if (d <= 0.0) return uv;
              vec2 p = (uv * 2.0 - 1.0) * uPanini.yz;
              float q = p.x / (d + 1.0), qq = q * q;
              float c = (sqrt(1.0 + qq * (1.0 - d * d)) - qq * d) / (1.0 + qq);
              return p * ((d + c) / ((d + 1.0) * c)) / uPaniniTan * 0.5 + 0.5;
            }
            vec2 paniniScreen(vec2 ndc) {
              float d = uPanini.x;
              if (d <= 0.0) return ndc;
              vec2 t = ndc * uPaniniTan;
              float c = inversesqrt(1.0 + t.x * t.x);
              return t * ((d + 1.0) * c / (d + c)) / uPanini.yz;
            }
            """;

    /**
     * Two strips standing on uBase: piece 0 is the arrowhead (no width at its tip on the
     * ground, wide at the top), piece 1 the beam above it, narrowing a little to its top.
     */
    private static final String VERT = "#version 330\n" + PANINI + """
            uniform mat4 uViewProjection;
            uniform vec3 uBase;
            uniform vec3 uSizes;
            uniform vec4 uWidths;
            uniform vec2 uPixel;
            uniform float uFocal;
            out vec2 vAcross;
            flat out int vPiece;
            const float NEAR_W = 0.05, TOP_SHARE = 0.6;
            void main() {
              int piece = gl_VertexID / 6, k = gl_VertexID - piece * 6;
              float h0 = piece == 0 ? uSizes.x : uSizes.y, h1 = piece == 0 ? uSizes.y : uSizes.z;
              vec2 w0 = piece == 0 ? vec2(0.0) : uWidths.zw;
              vec2 w1 = piece == 0 ? uWidths.xy : uWidths.zw * TOP_SHARE;
              vec4 a = uViewProjection * vec4(uBase + vec3(0.0, h0, 0.0), 1.0);
              vec4 b = uViewProjection * vec4(uBase + vec3(0.0, h1, 0.0), 1.0);
              if (a.w < NEAR_W && b.w < NEAR_W) { gl_Position = vec4(2.0, 2.0, 2.0, 1.0); return; }
              float u0 = a.w < NEAR_W ? (NEAR_W - a.w) / (b.w - a.w) : 0.0;
              float u1 = b.w < NEAR_W ? (NEAR_W - a.w) / (b.w - a.w) : 1.0;
              vec4 c0 = mix(a, b, u0), c1 = mix(a, b, u1);
              vec3 n0 = c0.xyz / c0.w, n1 = c1.xyz / c1.w;
              n0.xy = paniniScreen(n0.xy);
              n1.xy = paniniScreen(n1.xy);
              vec2 pixels = (n1.xy - n0.xy) / uPixel;
              float run = length(pixels);
              vec2 along = run > 1.0e-4 ? pixels / run : vec2(0.0, 1.0), side = vec2(-along.y, along.x);
              int corner = k < 3 ? k : (k == 3 ? 1 : k == 4 ? 3 : 2);
              bool atEnd = corner >= 2;
              float u = atEnd ? u1 : u0;
              vec2 w = mix(w0, w1, u);
              float halfPixels = max(w.x * uFocal / (atEnd ? c1.w : c0.w), w.y);
              float across = (corner & 1) == 1 ? 1.0 : -1.0;
              vec3 n = atEnd ? n1 : n0;
              vAcross = vec2(across, u);
              vPiece = piece;
              gl_Position = vec4(n.xy + side * across * halfPixels * uPixel, n.z, 1.0);
            }
            """;

    private static final String FRAG = "#version 330\n" + PANINI + """
            in vec2 vAcross;
            flat in int vPiece;
            uniform sampler2D uDepth;
            uniform float uDepthOn;
            uniform vec4 uViewport;
            uniform vec4 uColour;
            out vec4 fragColor;
            const float HIDDEN = %s;
            void main() {
              float x = abs(vAcross.x);
              float alpha = 1.0 - smoothstep(0.55, 1.0, x);
              if (vPiece == 1) alpha *= 1.0 - smoothstep(0.5, 1.0, vAcross.y);
              if (uDepthOn > 0.5) {
                vec2 uv = paniniFrame((gl_FragCoord.xy - uViewport.xy) / uViewport.zw);
                if (gl_FragCoord.z > textureLod(uDepth, uv, 0.0).r) alpha *= HIDDEN;
              }
              vec3 colour = mix(uColour.rgb, vec3(1.0), 0.2 * (1.0 - smoothstep(0.0, 0.45, x)));
              fragColor = vec4(colour, alpha * uColour.a);
            }
            """.formatted(Float.toString(HIDDEN));
}
