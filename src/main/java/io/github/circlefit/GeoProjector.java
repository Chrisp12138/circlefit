package io.github.circlefit;

import org.locationtech.proj4j.CRSFactory;
import org.locationtech.proj4j.CoordinateReferenceSystem;
import org.locationtech.proj4j.CoordinateTransform;
import org.locationtech.proj4j.CoordinateTransformFactory;
import org.locationtech.proj4j.ProjCoordinate;

/**
 * WGS84 lon/lat to UTM (meters) projection, chosen automatically from the
 * center of the local geographic extent.
 */
final class GeoProjector {
    private static final CRSFactory CRS_FACTORY = new CRSFactory();
    private static final CoordinateTransformFactory TRANSFORM_FACTORY = new CoordinateTransformFactory();
    private static final CoordinateReferenceSystem WGS84 =
            CRS_FACTORY.createFromParameters("WGS84",
                    "+proj=longlat +datum=WGS84 +no_defs");

    private final double centralMeridian;
    private final CoordinateTransform toUtm;
    private final CoordinateTransform toWgs84;

    private GeoProjector(double centralMeridian, CoordinateTransform toUtm, CoordinateTransform toWgs84) {
        this.centralMeridian = centralMeridian;
        this.toUtm = toUtm;
        this.toWgs84 = toWgs84;
    }

    /**
     * Selects a UTM zone around the center of the unwrapped boundary.
     */
    static GeoProjector forBoundary(double[][] boundary) {
        double west = Double.POSITIVE_INFINITY;
        double east = Double.NEGATIVE_INFINITY;
        double south = Double.POSITIVE_INFINITY;
        double north = Double.NEGATIVE_INFINITY;
        for (double[] vertex : boundary) {
            double longitude = boundary[0][0] + Math.IEEEremainder(vertex[0] - boundary[0][0], 360);
            west = Math.min(west, longitude);
            east = Math.max(east, longitude);
            south = Math.min(south, vertex[1]);
            north = Math.max(north, vertex[1]);
        }
        double lon = Math.IEEEremainder((west + east) / 2, 360);
        if (lon == -180) {
            lon = 180;
        }
        double lat = (south + north) / 2;
        int zone = (int) Math.floor((lon + 180.0) / 6.0) + 1;
        zone = Math.max(1, Math.min(60, zone));
        String hemisphere = lat >= 0 ? "" : " +south";
        CoordinateReferenceSystem utm = CRS_FACTORY.createFromParameters("UTM",
                "+proj=utm +zone=" + zone + hemisphere
                        + " +datum=WGS84 +units=m +no_defs");
        return new GeoProjector(zone * 6 - 183,
                TRANSFORM_FACTORY.createTransform(WGS84, utm),
                TRANSFORM_FACTORY.createTransform(utm, WGS84));
    }

    ProjCoordinate toUtm(double lon, double lat) {
        if (!Double.isFinite(lon) || !Double.isFinite(lat) || lon < -180 || lon > 180
                || lat < -80 || lat > 84 || Math.abs(Math.IEEEremainder(lon - centralMeridian, 360)) > 6) {
            throw new IllegalArgumentException("expected local WGS84 coordinates within the supported UTM extent");
        }
        ProjCoordinate result = new ProjCoordinate();
        toUtm.transform(new ProjCoordinate(lon, lat), result);
        return result;
    }

    ProjCoordinate toWgs84(double x, double y) {
        ProjCoordinate result = new ProjCoordinate();
        toWgs84.transform(new ProjCoordinate(x, y), result);
        return result;
    }
}
