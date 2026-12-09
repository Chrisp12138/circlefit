package io.github.circlefit;

import org.locationtech.proj4j.CRSFactory;
import org.locationtech.proj4j.CoordinateReferenceSystem;
import org.locationtech.proj4j.CoordinateTransform;
import org.locationtech.proj4j.CoordinateTransformFactory;
import org.locationtech.proj4j.ProjCoordinate;

/**
 * WGS84 lon/lat to UTM (meters) projection, chosen automatically from the
 * polygon centroid's longitude and latitude.
 */
final class GeoProjector {
    private static final CRSFactory CRS_FACTORY = new CRSFactory();
    private static final CoordinateTransformFactory TRANSFORM_FACTORY = new CoordinateTransformFactory();
    private static final CoordinateReferenceSystem WGS84 =
            CRS_FACTORY.createFromParameters("WGS84",
                    "+proj=longlat +datum=WGS84 +no_defs");

    private final CoordinateTransform toUtm;
    private final CoordinateTransform toWgs84;

    private GeoProjector(CoordinateTransform toUtm, CoordinateTransform toWgs84) {
        this.toUtm = toUtm;
        this.toWgs84 = toWgs84;
    }

    /**
     * Creates a projector for the UTM zone containing the given lon/lat.
     */
    static GeoProjector forLocation(double lon, double lat) {
        int zone = (int) Math.floor((lon + 180.0) / 6.0) + 1;
        zone = Math.max(1, Math.min(60, zone));
        String hemisphere = lat >= 0 ? "" : " +south";
        CoordinateReferenceSystem utm = CRS_FACTORY.createFromParameters("UTM",
                "+proj=utm +zone=" + zone + hemisphere
                        + " +datum=WGS84 +units=m +no_defs");
        return new GeoProjector(
                TRANSFORM_FACTORY.createTransform(WGS84, utm),
                TRANSFORM_FACTORY.createTransform(utm, WGS84));
    }

    ProjCoordinate toUtm(double lon, double lat) {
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
