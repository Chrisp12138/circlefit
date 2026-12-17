package io.github.circlefit;

import org.locationtech.jts.algorithm.locate.IndexedPointInAreaLocator;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Location;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.index.ItemVisitor;
import org.locationtech.jts.index.strtree.STRtree;
import org.locationtech.jts.operation.distance.IndexedFacetDistance;
import org.locationtech.proj4j.ProjCoordinate;

import java.util.ArrayList;
import java.util.List;

/**
 * Greedily packs a simple polygon with non-overlapping circles on a regular
 * grid, avoiding circular obstacles. All distances are in projected meters.
 * Use {@link CircleFit#wgs84} for local geographic input.
 */
public final class CircleFit {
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
     * Creates a reusable fitter for projected coordinates in meters.
     *
     * @param boundary the simple polygon boundary, open or closed
     * @param obstacles existing circles to avoid, null or empty for none
     * @param minRadius minimum circle radius in meters
     * @param gridResolution candidate grid spacing in meters
     * @return a fitter with a snapshot of both inputs
     */
    public static CircleFit inMeters(double[][] boundary, List<ExistingCircle> obstacles,
                                     double minRadius, double gridResolution) {
        validateRing(boundary);
        if (obstacles != null) {
            for (ExistingCircle obstacle : obstacles) {
                if (obstacle == null) {
                    throw new IllegalArgumentException("obstacle must not be null");
                }
            }
        }
        return new CircleFit(buildPolygon(boundary), obstacles == null ? List.of() : List.copyOf(obstacles),
                minRadius, gridResolution);
    }

    /**
     * Projects a local WGS84 area to one UTM zone, packs it and converts centers back.
     *
     * @param boundaryLonLat polygon vertices as longitude/latitude pairs
     * @param obstaclesWgs84 longitude, latitude and radius in meters, null or empty for none
     * @param minRadius minimum circle radius in meters
     * @param gridResolution candidate grid spacing in meters
     * @return longitude, latitude and projected radius in meters for each placement
     */
    public static List<double[]> wgs84(double[][] boundaryLonLat, List<double[]> obstaclesWgs84,
                                       double minRadius, double gridResolution) {
        validateRing(boundaryLonLat);
        GeoProjector projector = GeoProjector.forBoundary(boundaryLonLat);
        double[][] projected = new double[boundaryLonLat.length][];
        for (int index = 0; index < boundaryLonLat.length; index++) {
            double[] vertex = boundaryLonLat[index];
            ProjCoordinate point = projector.toUtm(vertex[0], vertex[1]);
            projected[index] = new double[]{point.x, point.y};
        }
        List<ExistingCircle> obstacles = new ArrayList<>();
        if (obstaclesWgs84 != null) {
            for (double[] obstacle : obstaclesWgs84) {
                if (obstacle == null || obstacle.length < 3) {
                    throw new IllegalArgumentException("expected longitude, latitude and radius");
                }
                ProjCoordinate point = projector.toUtm(obstacle[0], obstacle[1]);
                obstacles.add(new ExistingCircle(point.x, point.y, obstacle[2]));
            }
        }
        List<double[]> result = new ArrayList<>();
        for (Circle circle : inMeters(projected, obstacles, minRadius, gridResolution).fit()) {
            ProjCoordinate point = projector.toWgs84(circle.getX(), circle.getY());
            result.add(new double[]{point.x, point.y, circle.getRadius()});
        }
        return result;
    }

    /**
     * Runs greedy placement until no grid point admits the minimum radius.
     *
     * @return circles in descending radius order, breaking ties by x then y
     */
    public List<Circle> fit() {
        if (!Double.isFinite(minRadius) || minRadius <= 0
                || !Double.isFinite(gridResolution) || gridResolution <= 0) {
            throw new IllegalArgumentException("minRadius and gridResolution must be finite and positive");
        }
        Envelope bounds = boundary.getEnvelopeInternal();
        List<Circle> placed = new ArrayList<>();
        if (Math.min(bounds.getWidth(), bounds.getHeight()) < 2 * minRadius) {
            return placed;
        }

        int columns = axisCount(bounds.getWidth());
        int rows = axisCount(bounds.getHeight());
        long cells = (long) columns * rows;
        if (cells > Integer.MAX_VALUE - 8
                || 16 * cells + 8L * (columns + (long) rows) > Runtime.getRuntime().maxMemory()) {
            throw new IllegalArgumentException("grid too large, increase gridResolution");
        }
        double[] east = axis(bounds.getMinX(), bounds.getWidth(), columns);
        double[] north = axis(bounds.getMinY(), bounds.getHeight(), rows);
        CandidateHeap candidates = new CandidateHeap((int) cells);
        initialize(candidates, east, north, bounds);
        candidates.build();
        while (candidates.bestRadius() >= minRadius) {
            int best = candidates.bestIndex();
            int column = best / rows;
            int row = best % rows;
            double radius = candidates.bestRadius();
            placed.add(new Circle(east[column], north[row], radius));
            candidates.decrease(best, 0);
            int reach = (int) Math.min(Math.max(columns, rows), Math.ceil(2 * radius / gridResolution) + 1);
            int lastColumn = column + Math.min(reach, columns - 1 - column);
            int lastRow = row + Math.min(reach, rows - 1 - row);
            for (int col = Math.max(0, column - reach); col <= lastColumn; col++) {
                double deltaX = east[col] - east[column];
                for (int line = Math.max(0, row - reach); line <= lastRow; line++) {
                    int index = col * rows + line;
                    double previous = candidates.radius[index];
                    if (previous < minRadius) {
                        continue;
                    }
                    double deltaY = north[line] - north[row];
                    if (Math.abs(deltaX) >= radius + previous || Math.abs(deltaY) >= radius + previous) {
                        continue;
                    }
                    double clearance = Math.hypot(deltaX, deltaY) - radius;
                    if (clearance < previous) {
                        candidates.decrease(index, clearance >= minRadius ? clearance : 0);
                    }
                }
            }
        }
        return placed;
    }

    private int axisCount(double length) {
        double count = Math.ceil((length - 2 * minRadius) / gridResolution);
        if (!Double.isFinite(count) || count > Integer.MAX_VALUE - 8) {
            throw new IllegalArgumentException("grid too large, increase gridResolution");
        }
        return Math.max(1, (int) count);
    }

    private double[] axis(double minimum, double length, int count) {
        double start = minimum + (length - (count - 1) * gridResolution) / 2;
        double[] coordinates = new double[count];
        for (int index = 0; index < count; index++) {
            coordinates[index] = start + index * gridResolution;
            if (index > 0 && coordinates[index] <= coordinates[index - 1]) {
                throw new IllegalArgumentException("gridResolution is below coordinate precision");
            }
        }
        return coordinates;
    }

    private void initialize(CandidateHeap candidates, double[] east, double[] north, Envelope bounds) {
        boolean rectangle = boundary.isRectangle();
        IndexedPointInAreaLocator locator = rectangle ? null : new IndexedPointInAreaLocator(boundary);
        IndexedFacetDistance edges = rectangle ? null : new IndexedFacetDistance(boundary.getExteriorRing());
        ObstacleIndex index = obstacles.isEmpty() ? null : new ObstacleIndex(obstacles);
        Coordinate point = new Coordinate();
        for (int column = 0; column < east.length; column++) {
            point.x = east[column];
            double horizontal = Math.min(point.x - bounds.getMinX(), bounds.getMaxX() - point.x);
            for (int row = 0; row < north.length; row++) {
                point.y = north[row];
                double radius;
                if (rectangle) {
                    radius = Math.min(horizontal, Math.min(point.y - bounds.getMinY(), bounds.getMaxY() - point.y));
                } else {
                    if (locator.locate(point) != Location.INTERIOR) {
                        continue;
                    }
                    radius = edges.distance(boundary.getFactory().createPoint(point));
                }
                if (index != null && radius >= minRadius) {
                    radius = index.limit(point, radius);
                }
                if (radius >= minRadius) {
                    candidates.add(column * north.length + row, radius);
                }
            }
        }
    }

    private static void validateRing(double[][] vertices) {
        if (vertices == null || vertices.length < 3) {
            throw new IllegalArgumentException("boundary must have at least 3 vertices");
        }
        for (double[] vertex : vertices) {
            if (vertex == null || vertex.length < 2 || !Double.isFinite(vertex[0]) || !Double.isFinite(vertex[1])) {
                throw new IllegalArgumentException("expected finite coordinate pairs");
            }
        }
    }

    private static Polygon buildPolygon(double[][] vertices) {
        double[] last = vertices[vertices.length - 1];
        boolean closed = vertices[0][0] == last[0] && vertices[0][1] == last[1];
        Coordinate[] coordinates = new Coordinate[vertices.length + (closed ? 0 : 1)];
        for (int index = 0; index < vertices.length; index++) {
            coordinates[index] = new Coordinate(vertices[index][0], vertices[index][1]);
        }
        coordinates[coordinates.length - 1] = coordinates[0];
        Polygon polygon = new GeometryFactory().createPolygon(coordinates);
        if (!polygon.isValid() || !Double.isFinite(polygon.getArea()) || polygon.getArea() <= 0) {
            throw new IllegalArgumentException("boundary must be a valid simple polygon with positive area");
        }
        return polygon;
    }

    private static final class ObstacleIndex implements ItemVisitor {
        private final STRtree tree = new STRtree();
        private final Envelope search = new Envelope();
        private Coordinate center;
        private double radius;

        ObstacleIndex(List<ExistingCircle> obstacles) {
            for (ExistingCircle circle : obstacles) {
                double size = circle.getRadius();
                tree.insert(new Envelope(circle.getX() - size, circle.getX() + size,
                        circle.getY() - size, circle.getY() + size), circle);
            }
            tree.build();
        }

        double limit(Coordinate point, double maximum) {
            center = point;
            radius = maximum;
            search.init(point.x - maximum, point.x + maximum, point.y - maximum, point.y + maximum);
            tree.query(search, this);
            return radius;
        }

        @Override
        public void visitItem(Object item) {
            ExistingCircle obstacle = (ExistingCircle) item;
            double deltaX = center.x - obstacle.getX();
            double deltaY = center.y - obstacle.getY();
            double reach = radius + obstacle.getRadius();
            if (Math.abs(deltaX) < reach && Math.abs(deltaY) < reach) {
                radius = Math.min(radius, Math.hypot(deltaX, deltaY) - obstacle.getRadius());
            }
        }
    }

    private static final class CandidateHeap {
        final double[] radius;
        private final int[] heap;
        private final int[] position;
        private int size;

        CandidateHeap(int cells) {
            radius = new double[cells];
            heap = new int[cells];
            position = new int[cells];
        }

        void add(int index, double value) {
            radius[index] = value;
            position[index] = size;
            heap[size++] = index;
        }

        void build() {
            for (int slot = size / 2 - 1; slot >= 0; slot--) {
                siftDown(slot);
            }
        }

        int bestIndex() {
            return heap[0];
        }

        double bestRadius() {
            return size == 0 ? 0 : radius[bestIndex()];
        }

        void decrease(int index, double value) {
            radius[index] = value;
            siftDown(position[index]);
        }

        private boolean higher(int left, int right) {
            return radius[left] > radius[right] || (radius[left] == radius[right] && left < right);
        }

        private void siftDown(int slot) {
            int index = heap[slot];
            while (slot < size / 2) {
                int child = 2 * slot + 1;
                if (child + 1 < size && higher(heap[child + 1], heap[child])) {
                    child++;
                }
                if (!higher(heap[child], index)) {
                    break;
                }
                heap[slot] = heap[child];
                position[heap[slot]] = slot;
                slot = child;
            }
            heap[slot] = index;
            position[index] = slot;
        }
    }
}
