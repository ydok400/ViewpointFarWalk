package vpfarwalk;

import me.zed_0xff.zombie_buddy.Patch;

/**
 * Viewpoint slides the build preview (up to 1.5 tiles) toward where the crosshair ray
 * meets the ground at draw time. The Walk To spot no longer follows the crosshair, so
 * that slide only pulled the box off the spot as the view tilted: cancel it while aiming.
 */
@Patch(className = "viewpoint.render.PreviewAim", methodName = "aim")
public class Patch_WalkAimStill {
    @Patch.OnExit
    public static void exit() {
        FarWalk.unslide();
    }
}
