package io.github.circlefit;

import java.util.Objects;

/**
 * An existing circular obstacle that new circles must avoid, in meters.
 */
public final class ExistingCircle {
    private final double x;
    private final double y;
    private final double radius;

    public ExistingCircle(double x, double y, double radius) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(radius) || radius < 0) {
            throw new IllegalArgumentException("coordinates and radius must be finite, radius must be non-negative");
        }
        this.x = x;
        this.y = y;
        this.radius = radius;
    }

    public double getX() {
        return x;
    }

    public double getY() {
        return y;
    }

    public double getRadius() {
        return radius;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof ExistingCircle)) return false;
        ExistingCircle other = (ExistingCircle) obj;
        return Double.compare(x, other.x) == 0
                && Double.compare(y, other.y) == 0
                && Double.compare(radius, other.radius) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(x, y, radius);
    }

    @Override
    public String toString() {
        return "ExistingCircle{x=" + x + ", y=" + y + ", radius=" + radius + "}";
    }
}
