package vpfarwalk;

import me.zed_0xff.zombie_buddy.Patch;
import viewpoint.building.BuildAim;
import zombie.characters.IsoGameCharacter;

/** Viewpoint's crosshair target for build-style cursors; FarWalk replaces it for Walk To. */
@Patch(className = "viewpoint.building.BuildSight", methodName = "target")
public class Patch_WalkTarget {
    @Patch.OnExit
    public static void exit(@Patch.Argument(0) IsoGameCharacter character,
                            @Patch.Return(readOnly = false) BuildAim.Target target) {
        target = FarWalk.target(character, target);
    }
}
