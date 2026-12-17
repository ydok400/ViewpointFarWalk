package vpfarwalk;

import java.nio.FloatBuffer;

import me.zed_0xff.zombie_buddy.Patch;

/**
 * Viewpoint slides every build-cursor mark by the cursor's aim correction when it draws
 * them. The Walk To destination must stay put, so undo that slide for our tagged mark.
 */
@Patch(className = "viewpoint.render.GroundDraws", methodName = "moveBuild")
public class Patch_WalkMarkStill {
    @Patch.OnExit
    public static void exit(@Patch.Argument(0) FloatBuffer values, @Patch.Argument(1) int count,
                            @Patch.Argument(2) float dx, @Patch.Argument(3) float dz) {
        FarWalk.unshift(values, count, dx, dz);
    }
}
