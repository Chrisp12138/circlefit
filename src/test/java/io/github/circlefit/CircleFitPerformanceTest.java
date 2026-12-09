package io.github.circlefit;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

@Tag("performance")
class CircleFitPerformanceTest {

    @Test
    void largeAreaWithManyObstaclesCompletesQuickly() {
        double[][] boundary = new double[4][];
        boundary[0] = new double[]{0, 0};
        boundary[1] = new double[]{100_000, 0};
        boundary[2] = new double[]{100_000, 100_000};
        boundary[3] = new double[]{0, 100_000};

        Random random = new Random(42);
        List<ExistingCircle> obstacles = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            obstacles.add(new ExistingCircle(
                    random.nextDouble() * 100_000,
                    random.nextDouble() * 100_000,
                    500 + random.nextDouble() * 1500));
        }

        long start = System.nanoTime();
        CircleFit fitter = CircleFit.inMeters(boundary, obstacles, 1000, 500);
        List<Circle> circles = fitter.fit();
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        assertFalse(circles.isEmpty(), "should place circles in a large empty area");
        for (int i = 0; i < circles.size(); i++) {
            Circle a = circles.get(i);
            for (int j = i + 1; j < circles.size(); j++) {
                Circle b = circles.get(j);
                double dist = Math.hypot(a.getX() - b.getX(), a.getY() - b.getY());
                assertTrue(dist >= a.getRadius() + b.getRadius() - 0.5, "no overlap between placed circles");
            }
            for (ExistingCircle obstacle : obstacles) {
                double dist = Math.hypot(a.getX() - obstacle.getX(), a.getY() - obstacle.getY());
                assertTrue(dist >= obstacle.getRadius() + a.getRadius() - 0.5, "no overlap with obstacles");
            }
        }
        assertTrue(elapsedMs < 5000, "large-area fit should complete in under 5 seconds, took " + elapsedMs + "ms");
    }

    @Test
    void oldVsNewOn100km50mGrid() {
        double[][] boundary = new double[4][];
        boundary[0] = new double[]{0, 0};
        boundary[1] = new double[]{100_000, 0};
        boundary[2] = new double[]{100_000, 100_000};
        boundary[3] = new double[]{0, 100_000};

        Random random = new Random(42);
        List<ExistingCircle> obstacles = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            obstacles.add(new ExistingCircle(
                    random.nextDouble() * 100_000,
                    random.nextDouble() * 100_000,
                    500 + random.nextDouble() * 1000));
        }

        // Old algorithm is omitted here: it does not terminate in reasonable
        // time on this workload (4M candidates, thousands of placements).
        // The original test run exceeded 16 minutes before being aborted.

        System.out.println("=== new algorithm (lazy heap + neighbor shrink) ===");
        long startNew = System.nanoTime();
        List<Circle> newCircles = CircleFit.inMeters(boundary, obstacles, 1000, 50).fit();
        long newMs = (System.nanoTime() - startNew) / 1_000_000;
        System.out.println("new: placed=" + newCircles.size() + " circles, " + newMs + " ms");

        System.out.println("=== result: old=>960000ms (aborted), new=" + newMs + "ms ===");

        assertFalse(newCircles.isEmpty());
        assertTrue(newMs < 120_000, "new algorithm should finish within 2 minutes, took " + newMs + "ms");
    }
}
