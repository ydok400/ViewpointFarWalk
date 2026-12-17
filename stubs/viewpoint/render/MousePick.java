package viewpoint.render;
public final class MousePick {
    public static volatile Ask aim;
    public static volatile Hit aimHit;
    public static final class Ask {}
    public static final class Hit { public Ask ask() { return null; } public double x() { return 0; } public double y() { return 0; } public double z() { return 0; } }
}
