package io.github.circlefit;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

@Tag("performance")
class CircleFitPerformanceTest {
    private static final int SIDE = 100_000;
    private static final int MINIMUM = 1000;
    private static final double[][] BOUNDARY = {{0, 0}, {SIDE, 0}, {SIDE, SIDE}, {0, SIDE}};

    @Test
    void largeAreaWithManyObstacles() {
        runScenario(200, 1500, 500);
    }

    @Test
    void denseGridWithTwentyObstacles() {
        runScenario(20, 1000, 50);
    }

    private static void runScenario(int count, int variation, int spacing) {
        Random random = new Random(42);
        List<ExistingCircle> obstacles = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            obstacles.add(new ExistingCircle(random.nextDouble() * SIDE, random.nextDouble() * SIDE,
                    500 + random.nextDouble() * variation));
        }
        long start = System.nanoTime();
        List<Circle> circles = CircleFit.inMeters(BOUNDARY, obstacles, MINIMUM, spacing).fit();
        double elapsedMillis = (System.nanoTime() - start) / 1_000_000.0;
        double area = circles.stream().mapToDouble(circle -> Math.PI * circle.getRadius() * circle.getRadius()).sum();
        System.out.printf(Locale.ROOT, "grid=%dm obstacles=%d placed=%d coverage=%.4f%% fit=%.1fms%n",
                spacing, count, circles.size(), 100 * area / SIDE / SIDE, elapsedMillis);
        assertFalse(circles.isEmpty());
        double upperBound = SIDE / 2.0;
        for (int index = 0; index < circles.size(); index++) {
            Circle circle = circles.get(index);
            double radius = circle.getRadius();
            assertTrue(radius >= MINIMUM && radius <= upperBound);
            upperBound = radius;
            assertTrue(radius <= Math.min(circle.getX(), SIDE - circle.getX()));
            assertTrue(radius <= Math.min(circle.getY(), SIDE - circle.getY()));
            for (int previous = 0; previous < index; previous++) {
                Circle other = circles.get(previous);
                assertTrue(Math.hypot(circle.getX() - other.getX(), circle.getY() - other.getY())
                        >= radius + other.getRadius() - 1e-8);
            }
            for (ExistingCircle obstacle : obstacles) {
                assertTrue(Math.hypot(circle.getX() - obstacle.getX(), circle.getY() - obstacle.getY())
                        >= radius + obstacle.getRadius() - 1e-8);
            }
        }
        checkNoRemainingCenter(spacing, circles, obstacles);
    }

    private static void checkNoRemainingCenter(int spacing, List<Circle> circles, List<ExistingCircle> obstacles) {
        for (int east = MINIMUM + spacing / 2; east < SIDE - MINIMUM; east += spacing) {
            positions: for (int north = MINIMUM + spacing / 2; north < SIDE - MINIMUM; north += spacing) {
                for (Circle circle : circles) {
                    if (blocked(east, north, circle.getX(), circle.getY(), circle.getRadius())) {
                        continue positions;
                    }
                }
                for (ExistingCircle obstacle : obstacles) {
                    if (blocked(east, north, obstacle.getX(), obstacle.getY(), obstacle.getRadius())) {
                        continue positions;
                    }
                }
                fail("unfilled grid center at " + east + ", " + north);
            }
        }
    }

    private static boolean blocked(double east, double north, double centerX, double centerY, double radius) {
        double deltaX = east - centerX;
        double deltaY = north - centerY;
        double reach = radius + MINIMUM;
        return deltaX * deltaX + deltaY * deltaY < reach * reach;
    }
}
