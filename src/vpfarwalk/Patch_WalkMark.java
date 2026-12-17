package vpfarwalk;

import me.zed_0xff.zombie_buddy.Patch;
import viewpoint.core.Frame;

/** Viewpoint's per-frame build pass: also blink the square a Walk To is heading for. */
@Patch(className = "viewpoint.building.BuildDriver", methodName = "frame")
public class Patch_WalkMark {
    @Patch.OnExit
    public static void exit(@Patch.Argument(0) Frame frame) {
        FarWalk.mark(frame);
    }
}
