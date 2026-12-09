package io.github.circlefit;

import org.locationtech.proj4j.ProjCoordinate;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.LinearRing;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.operation.distance.IndexedFacetDistance;
import org.locationtech.jts.index.strtree.STRtree;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

/**
 * Finds a greedy set of non-overlapping circles inscribed in a polygon,
 * avoiding existing circular obstacles. Coordinates are in meters within a
 * projected CRS; use {@link CircleFit#wgs84} for geographic input.
 *
 * <p>The algorithm: shrink the polygon by the minimum radius, generate
 * candidate centers on a grid, compute each candidate's maximum feasible
 * radius, then greedily place the largest remaining circle using a priority
 * queue and R-tree-accelerated obstacle queries.
 */
public final class CircleFit {
    private final GeometryFactory geometryFactory = new GeometryFactory();
    private final Polygon boundary;
    private final List<ExistingCircle> obstacles;
    private final double minRadius;
    private final double gridResolution;

    private CircleFit(Polygon boundary, List<ExistingCircle> obstacles,
                      double minRadius, double gridResolution) {
        this.boundary = boundary;
        this.obstacles = obstacles;
        this.minRadius = minRadius;
        this.gridResolution = gridResolution;
    }

    /**
     * Creates a fitter in projected meter coordinates.
     *
     * @param boundary       the polygon boundary (closed or open ring accepted)
     * @param obstacles      existing circles to avoid, may be empty
     * @param minRadius      minimum circle radius in meters
     * @param gridResolution candidate grid spacing in meters
     */
    public static CircleFit inMeters(double[][] boundary,
                                     List<ExistingCircle> obstacles,
                                     double minRadius,
                                     double gridResolution) {
        return new CircleFit(buildPolygon(boundary), obstacles, minRadius, gridResolution);
    }

    /**
     * Creates a fitter with WGS84 lon/lat input, projecting to UTM internally.
     *
     * @param boundaryLonLat polygon vertices as {lon, lat} pairs
     * @param obstaclesWgs84 existing circles in lon/lat with meter radii
     * @param minRadius      minimum circle radius in meters
     * @param gridResolution candidate grid spacing in meters
     * @return result circles in lon/lat with meter radii
     */
    public static List<double[]> wgs84(double[][] boundaryLonLat,
                                       List<double[]> obstaclesWgs84,
                                       double minRadius,
                                       double gridResolution) {
        if (boundaryLonLat == null || boundaryLonLat.length < 3) {
            throw new IllegalArgumentException("boundary must have at least 3 vertices");
        }
        double centerLon = 0;
        double centerLat = 0;
        for (double[] vertex : boundaryLonLat) {
            centerLon += vertex[0];
            centerLat += vertex[1];
        }
        centerLon /= boundaryLonLat.length;
        centerLat /= boundaryLonLat.length;

        GeoProjector projector = GeoProjector.forLocation(centerLon, centerLat);

        double[][] projectedBoundary = new double[boundaryLonLat.length][];
        for (int i = 0; i < boundaryLonLat.length; i++) {
            ProjCoordinate p = projector.toUtm(boundaryLonLat[i][0], boundaryLonLat[i][1]);
            projectedBoundary[i] = new double[]{p.x, p.y};
        }

        List<ExistingCircle> projectedObstacles = new ArrayList<>();
        if (obstaclesWgs84 != null) {
            for (double[] obstacle : obstaclesWgs84) {
                ProjCoordinate p = projector.toUtm(obstacle[0], obstacle[1]);
                projectedObstacles.add(new ExistingCircle(p.x, p.y, obstacle[2]));
            }
        }

        List<Circle> result = inMeters(projectedBoundary, projectedObstacles,
                minRadius, gridResolution).fit();

        List<double[]> wgs84Result = new ArrayList<>(result.size());
        for (Circle circle : result) {
            ProjCoordinate p = projector.toWgs84(circle.getX(), circle.getY());
            wgs84Result.add(new double[]{p.x, p.y, circle.getRadius()});
        }
        return wgs84Result;
    }

    /**
     * Runs the greedy circle placement.
     *
     * @return placed circles sorted by descending radius
     */
    public List<Circle> fit() {
        if (minRadius <= 0) {
            throw new IllegalArgumentException("minRadius must be positive");
        }
        if (gridResolution <= 0) {
            throw new IllegalArgumentException("gridResolution must be positive");
        }

        Geometry shrunk = boundary.buffer(-minRadius);
        if (shrunk.isEmpty() || !(shrunk instanceof Polygon)) {
            return new ArrayList<>();
        }
        Polygon shrunkPolygon = (Polygon) shrunk;

        List<Candidate> candidates = generateCandidates(shrunkPolygon);
        if (candidates.isEmpty()) {
            return new ArrayList<>();
        }

        IndexedFacetDistance boundaryIndex = new IndexedFacetDistance(shrunkPolygon.getExteriorRing());
        STRtree obstacleTree = buildObstacleTree();
        STRtree candidateTree = buildCandidateTree(candidates);
        double maxCandidateRadius = 0;
        for (Candidate candidate : candidates) {
            maxCandidateRadius = Math.max(maxCandidateRadius, candidate.radius);
        }

        // Greedy with lazy-deletion heap: stale entries are skipped on poll,
        // only affected neighbors are re-pushed after each placement.
        PriorityQueue<Candidate> queue = new PriorityQueue<>(
                candidates.size(), Comparator.comparingDouble((Candidate c) -> c.radius).reversed());
        queue.addAll(candidates);

        List<Circle> placed = new ArrayList<>();
        while (!queue.isEmpty()) {
            Candidate best = queue.poll();
            if (best.placed || best.stale) {
                continue;
            }
            best.placed = true;
            placed.add(new Circle(best.x, best.y, best.radius));

            double searchRadius = best.radius + maxCandidateRadius;
            List<Candidate> neighbors = queryCandidates(candidateTree, best.x, best.y, searchRadius);
            for (Candidate candidate : neighbors) {
                if (candidate.placed) {
                    continue;
                }
                double dist = Math.hypot(candidate.x - best.x, candidate.y - best.y);
                double clearance = dist - best.radius;
                if (clearance < candidate.radius) {
                    candidate.stale = true;
                    candidate.radius = Math.max(clearance, 0);
                    queue.offer(candidate);
                }
            }
        }
        return placed;
    }

    private List<Candidate> generateCandidates(Polygon shrunk) {
        Envelope env = shrunk.getEnvelopeInternal();
        IndexedFacetDistance boundaryIndex = new IndexedFacetDistance(shrunk.getExteriorRing());
        List<Candidate> candidates = new ArrayList<>();
        for (double x = env.getMinX() + gridResolution / 2; x < env.getMaxX(); x += gridResolution) {
            for (double y = env.getMinY() + gridResolution / 2; y < env.getMaxY(); y += gridResolution) {
                Coordinate coordinate = new Coordinate(x, y);
                if (!shrunk.contains(geometryFactory.createPoint(coordinate))) {
                    continue;
                }
                double maxRadius = computeMaxRadius(x, y, shrunk, boundaryIndex);
                if (maxRadius >= minRadius) {
                    candidates.add(new Candidate(x, y, maxRadius));
                }
            }
        }
        return candidates;
    }

    private double computeMaxRadius(double x, double y, Polygon shrunk, IndexedFacetDistance boundaryIndex) {
        double boundaryClearance = boundaryIndex.distance(geometryFactory.createPoint(new Coordinate(x, y)));
        double radius = boundaryClearance;
        for (ExistingCircle obstacle : obstacles) {
            double dist = Math.hypot(x - obstacle.getX(), y - obstacle.getY()) - obstacle.getRadius();
            radius = Math.min(radius, dist);
        }
        return Math.max(radius, 0);
    }

    private STRtree buildCandidateTree(List<Candidate> candidates) {
        STRtree tree = new STRtree();
        for (Candidate candidate : candidates) {
            tree.insert(new Envelope(candidate.x, candidate.x, candidate.y, candidate.y), candidate);
        }
        tree.build();
        return tree;
    }

    @SuppressWarnings("unchecked")
    private List<Candidate> queryCandidates(STRtree tree, double x, double y, double searchRadius) {
        Envelope env = new Envelope(x - searchRadius, x + searchRadius, y - searchRadius, y + searchRadius);
        return tree.query(env);
    }

    private STRtree buildObstacleTree() {
        STRtree tree = new STRtree();
        for (ExistingCircle obstacle : obstacles) {
            Envelope env = new Envelope(
                    obstacle.getX() - obstacle.getRadius(), obstacle.getX() + obstacle.getRadius(),
                    obstacle.getY() - obstacle.getRadius(), obstacle.getY() + obstacle.getRadius());
            tree.insert(env, obstacle);
        }
        tree.build();
        return tree;
    }

    @SuppressWarnings("unchecked")
    private List<ExistingCircle> queryNearby(STRtree tree, double x, double y, double searchRadius) {
        Envelope env = new Envelope(
                x - searchRadius, x + searchRadius, y - searchRadius, y + searchRadius);
        return tree.query(env);
    }

    private static Polygon buildPolygon(double[][] vertices) {
        GeometryFactory factory = new GeometryFactory();
        int count = vertices.length;
        Coordinate[] coordinates = new Coordinate[count + 1];
        for (int i = 0; i < count; i++) {
            coordinates[i] = new Coordinate(vertices[i][0], vertices[i][1]);
        }
        coordinates[count] = coordinates[0];
        LinearRing ring = factory.createLinearRing(coordinates);
        return factory.createPolygon(ring, null);
    }

    private static final class Candidate {
        final double x;
        final double y;
        double radius;
        boolean placed;
        boolean stale;

        Candidate(double x, double y, double radius) {
            this.x = x;
            this.y = y;
            this.radius = radius;
        }
    }
}
