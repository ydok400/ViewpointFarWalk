package vpfarwalk;

import me.zed_0xff.zombie_buddy.Patch;

/** Each mouse poll: while Walk To is up in the view, the wheel moves the spot instead. */
@Patch(className = "zombie.input.Mouse", methodName = "update")
public class Patch_WalkWheel {
    @Patch.OnExit
    public static void exit() {
        FarWalk.wheel();
    }
}
