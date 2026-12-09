package io.github.circlefit;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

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
}
