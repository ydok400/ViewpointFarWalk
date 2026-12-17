package vpfarwalk;

import me.zed_0xff.zombie_buddy.Patch;
import viewpoint.render.FrameContext;

/**
 * Right after Viewpoint draws its ground marks (the green build squares) onto the
 * finished picture, draw the beam over the Walk To destination in the same place.
 */
@Patch(className = "viewpoint.render.GroundOverlay", methodName = "draw")
public class Patch_WalkBeam {
    @Patch.OnExit
    public static void exit(@Patch.Argument(0) FrameContext frame, @Patch.Argument(1) int depth) {
        Beam.draw(frame, depth);
    }
}
