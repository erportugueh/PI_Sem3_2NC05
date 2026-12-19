package pt.ipp.isep.dei.shoprobot.planning.fsiap.usfa01;

import pt.ipp.isep.dei.shoprobot.planning.fsiap.data.Uslp18Data.Stop;
import pt.ipp.isep.dei.shoprobot.planning.fsiap.data.Uslp18Data.StopType;

import java.util.ArrayList;
import java.util.List;

/**
 * Decompõe uma viagem de entrega em segmentos retilíneos entre pontos "point on surface"
 * (USLP07/USEI06, exportados em export-route.csv) e em tempos de espera (USLP12):
 * 10 min por loja visitada, 5 min por mudança de piso (elevador) e 10 min no local de entrega.
 * A viagem começa na estação do robô e termina com o regresso à mesma estação.
 */
public class DeliveryTripPlanner {

    public static final double EARTH_RADIUS_M = 6_371_000.0;
    public static final double SHOP_VISIT_S = 600.0;
    public static final double LEVEL_CHANGE_S = 300.0;
    public static final double DELIVERY_STOP_S = 600.0;

    /** Segmento entre dois pontos: distância horizontal percorrida e espera no ponto de chegada. */
    public record Segment(Stop from, Stop to, double distanceM, double waitAtArrivalS) {}

    public record TripProfile(List<Segment> segments, double distanceM, double waitTimeS,
                              int shopVisits, int levelChanges, int doorOpenings) {

        public double movingTimeS(double speedMps) {
            return distanceM / speedMps;
        }

        public double durationS(double speedMps) {
            return movingTimeS(speedMps) + waitTimeS;
        }
    }

    /**
     * Distância horizontal entre dois pontos WGS 84 pela aproximação equiretangular
     * (erro desprezável para distâncias de centenas de metros):
     * dx = R (lon2 - lon1) cos(lat_m), dy = R (lat2 - lat1).
     */
    public double horizontalDistanceM(double lon1Deg, double lat1Deg, double lon2Deg, double lat2Deg) {
        double latMeanRad = Math.toRadians(0.5 * (lat1Deg + lat2Deg));
        double dx = EARTH_RADIUS_M * Math.toRadians(lon2Deg - lon1Deg) * Math.cos(latMeanRad);
        double dy = EARTH_RADIUS_M * Math.toRadians(lat2Deg - lat1Deg);
        return Math.hypot(dx, dy);
    }

    /**
     * Constrói a viagem completa estação -> paragens -> estação.
     * Se o local de entrega e a estação estiverem em pisos diferentes, o regresso passa pelo elevador.
     */
    public TripProfile buildRoundTrip(Stop station, List<Stop> routeStops, Stop elevator) {
        List<Stop> points = new ArrayList<>();
        points.add(station);
        points.addAll(routeStops);

        Stop last = routeStops.isEmpty() ? station : routeStops.get(routeStops.size() - 1);
        if (Double.compare(last.level(), station.level()) != 0) {
            points.add(new Stop(StopType.ELEVATOR, elevator.name(), last.level(),
                    elevator.longitude(), elevator.latitude()));
            points.add(new Stop(StopType.ELEVATOR, elevator.name(), station.level(),
                    elevator.longitude(), elevator.latitude()));
        }
        points.add(station);

        List<Segment> segments = new ArrayList<>();
        double distance = 0.0;
        double wait = 0.0;
        int shops = 0;
        int levelChanges = 0;
        int deliveries = 0;

        for (int i = 1; i < points.size(); i++) {
            Stop a = points.get(i - 1);
            Stop b = points.get(i);
            double d = horizontalDistanceM(a.longitude(), a.latitude(), b.longitude(), b.latitude());
            double w = 0.0;
            if (Double.compare(a.level(), b.level()) != 0) {
                w += LEVEL_CHANGE_S;
                levelChanges++;
            }
            if (i < points.size() - 1) { // a chegada final à estação não tem espera
                if (b.type() == StopType.SHOP) {
                    w += SHOP_VISIT_S;
                    shops++;
                } else if (b.type() == StopType.DELIVERY) {
                    w += DELIVERY_STOP_S;
                    deliveries++;
                }
            }
            segments.add(new Segment(a, b, d, w));
            distance += d;
            wait += w;
        }
        // Uma abertura de porta por loja visitada e uma na entrega (USFA02).
        return new TripProfile(List.copyOf(segments), distance, wait, shops, levelChanges, shops + deliveries);
    }
}
