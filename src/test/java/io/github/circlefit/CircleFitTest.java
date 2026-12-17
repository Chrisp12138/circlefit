package io.github.circlefit;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class CircleFitTest {

    private static final double[][] SQUARE_1000 = {
            {0, 0}, {1000, 0}, {1000, 1000}, {0, 1000}
    };

    @Test
    void noObstaclesPlacesCirclesInSquare() {
        CircleFit fitter = CircleFit.inMeters(SQUARE_1000, new ArrayList<>(), 100, 50);
        List<Circle> circles = fitter.fit();
        assertFalse(circles.isEmpty(), "should place at least one circle in an empty square");
        for (Circle circle : circles) {
            assertTrue(circle.getRadius() >= 100, "radius must be at least minRadius");
            assertTrue(circle.getX() > 100 && circle.getX() < 900, "center inside shrunk square");
            assertTrue(circle.getY() > 100 && circle.getY() < 900, "center inside shrunk square");
        }
    }

    @Test
    void obstacleAvoidsCenter() {
        List<ExistingCircle> obstacles = List.of(new ExistingCircle(500, 500, 200));
        CircleFit fitter = CircleFit.inMeters(SQUARE_1000, obstacles, 100, 50);
        List<Circle> circles = fitter.fit();
        for (Circle circle : circles) {
            double distToObstacle = Math.hypot(circle.getX() - 500, circle.getY() - 500);
            assertTrue(distToObstacle >= 200 + circle.getRadius() - 0.5,
                    "placed circle must not overlap obstacle");
        }
        assertFalse(circles.isEmpty());
    }

    @Test
    void circlesDoNotOverlapEachOther() {
        CircleFit fitter = CircleFit.inMeters(SQUARE_1000, new ArrayList<>(), 100, 50);
        List<Circle> circles = fitter.fit();
        for (int i = 0; i < circles.size(); i++) {
            for (int j = i + 1; j < circles.size(); j++) {
                Circle a = circles.get(i);
                Circle b = circles.get(j);
                double dist = Math.hypot(a.getX() - b.getX(), a.getY() - b.getY());
                assertTrue(dist >= a.getRadius() + b.getRadius() - 0.5,
                        "placed circles must not overlap");
            }
        }
    }

    @Test
    void shrunkEmptyReturnsNoCircles() {
        double[][] tiny = {{0, 0}, {50, 0}, {50, 50}, {0, 50}};
        CircleFit fitter = CircleFit.inMeters(tiny, new ArrayList<>(), 100, 50);
        List<Circle> circles = fitter.fit();
        assertTrue(circles.isEmpty(), "boundary too small for minRadius");
    }

    @Test
    void wgs84EndToEnd() {
        double[][] boundary = {
                {116.35, 39.85}, {116.35, 39.95}, {116.45, 39.95}, {116.45, 39.85}
        };
        List<double[]> obstacles = List.of(
                new double[]{116.38, 39.91, 1000},
                new double[]{116.40, 39.925, 1000}
        );
        List<double[]> result = CircleFit.wgs84(boundary, obstacles, 500, 200);
        assertFalse(result.isEmpty(), "should find space in a 10km square");
        for (double[] circle : result) {
            assertEquals(3, circle.length);
            assertTrue(circle[2] >= 500, "radius in meters must be >= minRadius");
            assertTrue(circle[0] > 116.3 && circle[0] < 116.5, "lon in range");
            assertTrue(circle[1] > 39.8 && circle[1] < 40.0, "lat in range");
        }
    }

    @Test
    void invalidMinRadiusThrows() {
        CircleFit fitter = CircleFit.inMeters(SQUARE_1000, new ArrayList<>(), 0, 50);
        assertThrows(IllegalArgumentException.class, fitter::fit);
    }

    @Test
    void invalidBoundaryThrows() {
        double[][] tooSmall = {{0, 0}, {1, 1}};
        assertThrows(IllegalArgumentException.class,
                () -> CircleFit.wgs84(tooSmall, null, 100, 50));
    }

    @Test
    void usesOriginalBoundaryIncludingExactFits() {
        assertEquals(List.of(new Circle(150, 150, 150)),
                CircleFit.inMeters(box(300, 300), null, 100, 20).fit());
        assertEquals(List.of(new Circle(100, 100, 100)),
                CircleFit.inMeters(box(200, 200), List.of(), 100, 50).fit());
        assertEquals(new Circle(500, 500, 500),
                CircleFit.inMeters(SQUARE_1000, null, 100, 32).fit().get(0));
        assertEquals(List.of(new Circle(115, 100, 100)),
                CircleFit.inMeters(box(230, 200), null, 100, 500).fit());
    }

    @Test
    void keepsFeasibleCandidatesAfterRadiusReduction() {
        List<Circle> circles = CircleFit.inMeters(box(230, 200), List.of(), 20, 10).fit();
        assertEquals(List.of(new Circle(95, 95, 95),
                new Circle(195, 165, Math.hypot(100, 70) - 95),
                new Circle(195, 25, 25)), circles);
    }

    @Test
    void narrowNeckKeepsBothRegionsAndRespectsConcaveEdges() {
        double[][] boundary = {{0, 0}, {1000, 0}, {1000, 450}, {1400, 450}, {1400, 0},
                {2400, 0}, {2400, 1000}, {1400, 1000}, {1400, 550}, {1000, 550}, {1000, 1000}, {0, 1000}};
        List<Circle> circles = CircleFit.inMeters(boundary, List.of(), 100, 20).fit();
        assertEquals(List.of(new Circle(490, 490, 490), new Circle(1890, 490, 490)), circles);
    }

    @Test
    void includesExternalObstaclesAndAllowsTangency() {
        ExistingCircle outside = new ExistingCircle(-100, 100, 200);
        assertTrue(CircleFit.inMeters(box(200, 200), List.of(outside), 100, 50).fit().isEmpty());
        ExistingCircle tangent = new ExistingCircle(-100, 100, 100);
        assertEquals(List.of(new Circle(100, 100, 100)),
                CircleFit.inMeters(box(200, 200), List.of(tangent), 100, 50).fit());
    }

    @Test
    void snapshotsInputsAndSupportsClosedRings() {
        double[][] closed = {{0, 0}, {300, 0}, {300, 300}, {0, 300}, {0, 0}};
        List<ExistingCircle> obstacles = new ArrayList<>();
        CircleFit fitter = CircleFit.inMeters(closed, obstacles, 100, 20);
        obstacles.add(new ExistingCircle(150, 150, 300));
        closed[0][0] = 999;
        assertEquals(List.of(new Circle(150, 150, 150)), fitter.fit());
        assertEquals(fitter.fit(), fitter.fit());
    }

    @Test
    void concurrentFitsHaveIndependentWorkingState() {
        double[][] boundary = {{0, 0}, {800, 0}, {800, 400}, {400, 400}, {400, 800}, {0, 800}};
        CircleFit fitter = CircleFit.inMeters(boundary, List.of(new ExistingCircle(400, 100, 60)), 20, 15);
        List<Circle> expected = fitter.fit();
        assertFalse(expected.isEmpty());
        IntStream.range(0, 16).parallel().forEach(iteration -> assertEquals(expected, fitter.fit()));
    }

    @Test
    void rejectsInvalidInputsBeforeEnumeratingTheGrid() {
        for (double invalid : new double[]{0, -1, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class,
                    () -> CircleFit.inMeters(SQUARE_1000, null, invalid, 10).fit());
            assertThrows(IllegalArgumentException.class,
                    () -> CircleFit.inMeters(SQUARE_1000, null, 10, invalid).fit());
        }
        assertThrows(IllegalArgumentException.class, () -> new ExistingCircle(Double.NaN, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new ExistingCircle(1, 2, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> CircleFit.inMeters(null, null, 10, 10));
        assertThrows(IllegalArgumentException.class, () -> CircleFit.inMeters(SQUARE_1000, null, 1, 0.0001).fit());
        assertThrows(IllegalArgumentException.class, () -> CircleFit.inMeters(
                new double[][]{{0, 0}, {1, 1}, {0, 1}, {1, 0}}, null, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> CircleFit.inMeters(
                new double[][]{{0, 0}, {1, 1}, {0}}, null, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> CircleFit.inMeters(
                new double[][]{{0, 0}, {1, 1}, {Double.NaN, 1}}, null, 1, 1));
    }

    @Test
    void projectsLocalDatelineCrossingInSouthernHemisphere() {
        double[][] boundary = {{179.99, -1}, {-179.99, -1}, {-179.99, -0.98}, {179.99, -0.98}};
        double[] largest = CircleFit.wgs84(boundary, null, 100, 50).get(0);
        assertEquals(180, Math.abs(largest[0]), 0.001);
        assertEquals(-0.99, largest[1], 0.001);
        assertEquals(1100, largest[2], 20);
    }

    @Test
    void rejectsCoordinatesOutsideLocalProjection() {
        assertThrows(IllegalArgumentException.class, () -> CircleFit.wgs84(
                new double[][]{{0, 85}, {1, 85}, {1, 86}}, null, 100, 50));
        assertThrows(IllegalArgumentException.class, () -> CircleFit.wgs84(
                new double[][]{{-50, 0}, {50, 0}, {50, 1}}, null, 100, 50));
        assertThrows(IllegalArgumentException.class, () -> CircleFit.wgs84(
                box(1, 1), List.of(new double[]{0.5, 0.5}), 100, 50));
    }

    @Test
    void agreesWithExhaustiveGreedyOnRandomSmallGrids() {
        Random random = new Random(42);
        for (int trial = 0; trial < 100; trial++) {
            int width = 20 + 2 * random.nextInt(12);
            int height = 20 + 2 * random.nextInt(12);
            int minimum = 1 + random.nextInt(5);
            List<ExistingCircle> obstacles = new ArrayList<>();
            for (int index = 0; index < trial % 8; index++) {
                obstacles.add(new ExistingCircle(random.nextInt(width + 20) - 10,
                        random.nextInt(height + 20) - 10, random.nextDouble() * 12));
            }
            List<Circle> actual = CircleFit.inMeters(box(width, height), obstacles, minimum, 2).fit();
            assertEquals(exhaustiveGreedy(width, height, minimum, obstacles), actual, "trial " + trial);
        }
    }

    private static List<Circle> exhaustiveGreedy(int width, int height, int minimum, List<ExistingCircle> obstacles) {
        List<Circle> placed = new ArrayList<>();
        while (true) {
            Circle best = null;
            for (int east = minimum + 1; east < width - minimum; east += 2) {
                for (int north = minimum + 1; north < height - minimum; north += 2) {
                    double radius = Math.min(Math.min(east, width - east), Math.min(north, height - north));
                    for (ExistingCircle obstacle : obstacles) {
                        radius = Math.min(radius, Math.hypot(east - obstacle.getX(), north - obstacle.getY())
                                - obstacle.getRadius());
                    }
                    for (Circle chosen : placed) {
                        radius = Math.min(radius, Math.hypot(east - chosen.getX(), north - chosen.getY())
                                - chosen.getRadius());
                    }
                    if (radius >= minimum && (best == null || radius > best.getRadius())) {
                        best = new Circle(east, north, radius);
                    }
                }
            }
            if (best == null) {
                return placed;
            }
            placed.add(best);
        }
    }

    private static double[][] box(double width, double height) {
        return new double[][]{{0, 0}, {width, 0}, {width, height}, {0, height}};
    }
}
