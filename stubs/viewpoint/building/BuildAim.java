package viewpoint.building;
public final class BuildAim {
    public static Target at(viewpoint.render.MousePick.Hit hit, Line line, int z, java.util.function.DoubleBinaryOperator ground, double up) { return null; }
    public static final class Target {
        public Target(int x, int y, int z, double pointX, double pointY, double up, double along) {}
        public int x() { return 0; } public int y() { return 0; } public int z() { return 0; }
        public double pointX() { return 0; } public double pointY() { return 0; } public double up() { return 0; } public double along() { return 0; }
    }
    public static final class Line { public Line(double x, double y, double up, double east, double south, double rise) {} }
}
