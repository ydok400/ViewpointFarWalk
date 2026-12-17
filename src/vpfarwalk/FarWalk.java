package vpfarwalk;

import java.lang.reflect.Field;
import java.nio.FloatBuffer;

import se.krka.kahlua.vm.KahluaTable;
import viewpoint.building.BuildAim;
import viewpoint.building.BuildDriver;
import viewpoint.core.Frame;
import viewpoint.far.Relief;
import viewpoint.input.CrosshairAim;
import viewpoint.input.Look;
import viewpoint.render.FarRelief;
import viewpoint.render.GroundDraws;
import zombie.Lua.LuaManager;
import zombie.characters.IsoGameCharacter;
import zombie.characters.IsoPlayer;
import zombie.input.Mouse;
import zombie.iso.IsoCell;
import zombie.iso.IsoWorld;

/**
 * Far "Walk To" for Viewpoint's first-person view.
 *
 * Viewpoint drives every build-style cursor (vanilla Walk To is one: ISWalkToCursor)
 * from the crosshair, through BuildSight.target(). That method drops any spot more
 * than Tuning.buildReach (12 tiles) from the player, so Walk To dies past 12 tiles.
 *
 * While the Walk To cursor is up, this takes the spot over: it lies straight ahead
 * of the player in the direction you face, at a distance only the mouse wheel sets
 * (wheel up = further, wheel down = closer). Looking up or down changes nothing, so
 * the spot no longer jumps about as the crosshair crosses near and far things.
 * The distance starts at START each time Walk To is opened.
 * Every other build cursor keeps Viewpoint's behavior.
 */
public final class FarWalk {
    /** Tiles the spot moves per wheel notch. */
    static final double STEP = 3.0;
    /** Furthest the spot may be from the player, in tiles. */
    static final double MAX = 80.0;
    /** Closest the spot may be pulled in, in tiles. */
    static final double MIN = 1.5;
    /** How far ahead the spot starts when Walk To opens, in tiles. */
    static final double START = 8.0;
    /** Height of one floor in Viewpoint's units (BuildAim uses the same). */
    static final double LEVEL = 2.4494896;
    /** The destination square is shown for this long, then hidden for this long. */
    static final long BLINK_NANOS = 400_000_000L;
    /**
     * GroundDraws stores each mark as 8 floats: x, y, aimed, kind, then 4 corner heights.
     * Build marks always store 1 in "aimed" and the shader ignores it for them, so that
     * slot carries our tag to tell the destination mark apart at draw time.
     */
    static final int MARK_VALUES = 8, MARK_AIMED = 2, MARK_KIND = 3;
    static final float STILL_TAG = 1.5f;
    private static Field markCountField, marksField;
    /** PreviewAim's draw-time slide: slideX, slideZ, squaresX, squaresZ. */
    private static Field[] slides;

    private static volatile double distance = START;
    /** The last direction faced (unit, flat), kept for when the view points straight up or down. */
    private static double facingEast = 1, facingSouth = 0;
    private static volatile KahluaTable cursor;
    private static final double[] line = new double[6];
    private static boolean failed;

    private FarWalk() {}

    /** The open Walk To cursor of player 1, or null. Resets the distance when a new one opens. */
    static KahluaTable walkCursor() {
        IsoWorld world = IsoWorld.instance;
        if (world == null || world.currentCell == null || LuaManager.env == null) return null;
        IsoPlayer player = IsoPlayer.players[0];
        if (player == null) return null;
        KahluaTable drag = world.currentCell.getDrag(player.getPlayerNum());
        if (drag == null) return null;
        Object walk = LuaManager.env.rawget("ISWalkToCursor");
        if (walk == null || drag.getMetatable() != walk) return null;
        if (drag != cursor) {
            cursor = drag;
            distance = START;
        }
        return drag;
    }

    /** After Mouse.update(): while Walk To is up in the view, the wheel moves the spot. */
    public static void wheel() {
        int delta = Mouse.wheelDelta;
        if (delta == 0 || failed || !Look.captured) return;
        try {
            if (walkCursor() == null) return;
        } catch (Throwable t) {
            fail(t);
            return;
        }
        int notches = Math.abs(delta) >= 120 ? delta / 120 : delta;
        distance = Math.max(MIN, Math.min(MAX, distance + notches * STEP));
        Mouse.wheelDelta = 0;
    }

    /** After BuildSight.target(): the Walk To spot, ahead of the player at the wheel distance. */
    public static BuildAim.Target target(IsoGameCharacter character, BuildAim.Target found) {
        if (character == null || failed) return found;
        try {
            return walkTarget(character, found);
        } catch (Throwable t) {
            fail(t);
            return found;
        }
    }

    private static BuildAim.Target walkTarget(IsoGameCharacter character, BuildAim.Target found) {
        if (walkCursor() == null) {
            Beam.clearAim();
            return found;
        }
        if (CrosshairAim.line(line)) {
            double east = line[3], south = line[4], flat = Math.hypot(east, south);
            if (flat > 1e-3) {
                facingEast = east / flat;
                facingSouth = south / flat;
            }
        }

        int z = (int) Math.floor(character.getZ());
        FarRelief.Lift lift = Relief.current();
        double px = character.getX(), py = character.getY();
        IsoWorld world = IsoWorld.instance;
        IsoCell cell = world.currentCell;
        // Step back toward the player past the map's edge or unloaded ground, without
        // changing the wheel distance: it comes back as soon as the ground is there.
        for (double along = distance; along >= MIN; along -= 0.5) {
            double tx = px + facingEast * along, ty = py + facingSouth * along;
            int x = (int) Math.floor(tx), y = (int) Math.floor(ty);
            if (!world.isValidSquare(x, y, z) || cell.getGridSquare(x, y, z) == null) continue;
            double up = z * LEVEL + (lift == null ? 0 : lift.scene(tx, ty));
            Beam.aim(x, y, z, lift == null ? 0 : lift.scene(x + 0.5, y + 0.5));
            return new BuildAim.Target(x, y, z, tx, ty, up, Double.NaN);
        }
        Beam.clearAim();
        return found;
    }

    /**
     * Each view frame: blink the game's green square on the tile the last Walk To is
     * heading for. The Lua side (ViewpointFarWalk.lua) sets ViewpointFarWalk.dest
     * when Walk To is clicked and clears it when that walk ends or is cancelled.
     */
    public static void mark(Frame frame) {
        if (frame == null || failed || LuaManager.env == null) return;
        try {
            if (walkCursor() == null) Beam.clearAim();
            if (!(LuaManager.env.rawget("ViewpointFarWalk") instanceof KahluaTable mod)
                    || !(mod.rawget("dest") instanceof KahluaTable dest)
                    || !(dest.rawget("x") instanceof Double dx && dest.rawget("y") instanceof Double dy
                         && dest.rawget("z") instanceof Double dz)) {
                Beam.clear();
                return;
            }
            int x = dx.intValue(), y = dy.intValue(), z = dz.intValue();
            FarRelief.Lift lift = Relief.current();
            Beam.at(x, y, z, lift == null ? 0 : lift.scene(x + 0.5, y + 0.5));

            if ((System.nanoTime() / BLINK_NANOS) % 2 != 0) return;
            GroundDraws ground = frame.scene.groundDraws;
            int before = markCount(ground);
            BuildDriver.markSquare(frame, x, y, z, true);
            if (markCount(ground) > before) {
                marks(ground)[before * MARK_VALUES + MARK_AIMED] = STILL_TAG;
            }
        } catch (Throwable t) {
            Beam.clear();
            Beam.clearAim();
            fail(t);
        }
    }

    /**
     * Render side, after GroundDraws.moveBuild(): Viewpoint slides all build-cursor marks
     * by the cursor's aim correction (PreviewAim.squaresX/Z), which pushed the destination
     * square onto a neighbouring tile while the Walk To cursor was open. Slide ours back.
     */
    public static void unshift(FloatBuffer values, int count, float dx, float dz) {
        if (values == null || (dx == 0 && dz == 0)) return;
        try {
            for (int i = 0; i < count; i++) {
                int at = i * MARK_VALUES;
                if (values.get(at + MARK_AIMED) != STILL_TAG || values.get(at + MARK_KIND) == 0) continue;
                values.put(at, values.get(at) - dx);
                values.put(at + 1, values.get(at + 1) - dz);
            }
        } catch (Throwable t) {
            fail(t);
        }
    }

    /**
     * Render side, after PreviewAim.aim(): while the Walk To cursor aims, take away the
     * slide toward the crosshair's ground point, so the box stays on the spot (and its beam).
     */
    public static void unslide() {
        if (failed || !Beam.aiming()) return;
        try {
            if (slides == null) {
                Class<?> aim = Class.forName("viewpoint.render.PreviewAim", false, GroundDraws.class.getClassLoader());
                Field[] f = new Field[4];
                String[] names = { "slideX", "slideZ", "squaresX", "squaresZ" };
                for (int i = 0; i < 4; i++) {
                    f[i] = aim.getDeclaredField(names[i]);
                    f[i].setAccessible(true);
                }
                slides = f;
            }
            for (Field f : slides) f.setFloat(null, 0f);
        } catch (Throwable t) {
            fail(t);
        }
    }

    private static int markCount(GroundDraws ground) throws ReflectiveOperationException {
        if (markCountField == null) {
            Field f = GroundDraws.class.getDeclaredField("markCount");
            f.setAccessible(true);
            markCountField = f;
        }
        return markCountField.getInt(ground);
    }

    private static float[] marks(GroundDraws ground) throws ReflectiveOperationException {
        if (marksField == null) {
            Field f = GroundDraws.class.getDeclaredField("marks");
            f.setAccessible(true);
            marksField = f;
        }
        return (float[]) marksField.get(ground);
    }

    private static void fail(Throwable t) {
        if (failed) return;
        failed = true;
        System.out.println("[ViewpointFarWalk] turned off after an error (Viewpoint may have changed): " + t);
        t.printStackTrace(System.out);
    }
}
