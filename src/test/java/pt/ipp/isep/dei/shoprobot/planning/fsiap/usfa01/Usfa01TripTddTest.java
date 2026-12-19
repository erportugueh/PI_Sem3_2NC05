package pt.ipp.isep.dei.shoprobot.planning.fsiap.usfa01;

import org.junit.jupiter.api.Test;
import pt.ipp.isep.dei.shoprobot.planning.fsiap.data.Uslp18Data.Stop;
import pt.ipp.isep.dei.shoprobot.planning.fsiap.data.Uslp18Data.StopType;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Casos verificados à mão no relatório (USFA01, Casos de Teste 4 a 7). */
class Usfa01TripTddTest {

    private final EnergyModelCalculator energyCalc = new EnergyModelCalculator();
    private final DeliveryTripPlanner planner = new DeliveryTripPlanner();
    private final TripEnergyEvaluator evaluator = new TripEnergyEvaluator(new BatteryPackModel());

    private static final double LON = -8.655;
    private static final double LAT = 41.180;

    @Test
    void shouldMatchHandCalculatedDragForce() {
        // F_d = 0.5 x 1.2 x 1.0 x 0.4 x 1.5^2 = 0.54 N
        assertEquals(0.54, energyCalc.dragForceN(1.0, 0.4, 1.5), 1e-9);
    }

    @Test
    void shouldMatchHandCalculatedTripEnergyWithWait() {
        // P_el = 37.970625 W durante 100 s + 30 W x 600 s = 3797.0625 + 18000 = 21797.0625 J
        double e = energyCalc.tripEnergyJ(35.0, 30.0, FloorType.CERAMIC,
                List.of(new EnergyModelCalculator.Segment(100.0, 1.0, 0.0)), 600.0, 0.0);
        assertEquals(21797.0625, e, 1e-6);
    }

    @Test
    void shouldMatchHandCalculatedHorizontalDistance() {
        // dy = 6371000 x (0.001 x pi/180) = 111.1949 m ; dx = 111.1949 x cos(41.18°) = 83.6903 m
        assertEquals(111.194927, planner.horizontalDistanceM(LON, LAT, LON, LAT + 0.001), 1e-5);
        assertEquals(83.690282, planner.horizontalDistanceM(LON, 41.18, LON + 0.001, 41.18), 1e-5);
    }

    @Test
    void shouldBuildSameLevelRoundTrip() {
        Stop station = new Stop(StopType.STATION, "S", 0.0, LON, LAT);
        List<Stop> route = List.of(
                new Stop(StopType.SHOP, "Loja", 0.0, LON, LAT + 0.001),
                new Stop(StopType.DELIVERY, "Entrega", 0.0, LON, LAT));
        Stop elevator = new Stop(StopType.ELEVATOR, "E", 0.0, LON, LAT);

        DeliveryTripPlanner.TripProfile trip = planner.buildRoundTrip(station, route, elevator);

        assertEquals(2 * 111.194927, trip.distanceM(), 1e-4);
        assertEquals(600.0 + 600.0, trip.waitTimeS(), 1e-9);
        assertEquals(1, trip.shopVisits());
        assertEquals(0, trip.levelChanges());
        assertEquals(2, trip.doorOpenings());
    }

    @Test
    void shouldReturnThroughElevatorWhenDeliveryIsOnAnotherLevel() {
        Stop station = new Stop(StopType.STATION, "S", 0.0, LON, LAT);
        Stop elevator = new Stop(StopType.ELEVATOR, "E", 0.0, LON, LAT);
        List<Stop> route = List.of(
                new Stop(StopType.SHOP, "Loja", 0.0, LON, LAT + 0.001),
                new Stop(StopType.ELEVATOR, "E", 0.0, LON, LAT),
                new Stop(StopType.ELEVATOR, "E", 1.0, LON, LAT),
                new Stop(StopType.DELIVERY, "Entrega", 1.0, LON, LAT + 0.001));

        DeliveryTripPlanner.TripProfile trip = planner.buildRoundTrip(station, route, elevator);

        // 4 troços de 111.19 m; esperas: loja 600 + elevador 300 + entrega 600 + elevador no regresso 300
        assertEquals(4 * 111.194927, trip.distanceM(), 1e-4);
        assertEquals(1800.0, trip.waitTimeS(), 1e-9);
        assertEquals(2, trip.levelChanges());
        assertEquals(2, trip.doorOpenings());
    }

    @Test
    void shouldMatchHandCalculatedTripEnergyBatteryAndReserveDecision() {
        Stop station = new Stop(StopType.STATION, "S", 0.0, LON, LAT);
        List<Stop> route = List.of(
                new Stop(StopType.SHOP, "Loja", 0.0, LON, LAT + 0.001),
                new Stop(StopType.DELIVERY, "Entrega", 0.0, LON, LAT));
        DeliveryTripPlanner.TripProfile trip = planner.buildRoundTrip(station, route, station);

        // Robô standard, 25 kg, vinil, 1.0 m/s, sem refrigeração
        TripEnergyEvaluator.EnergyBreakdown e =
                evaluator.evaluate(35.0, 25.0, FloorType.VINYL, 1.0, 0.0, trip);

        assertEquals(2454.350018, e.tractionJ(), 1e-3);   // F_rr d / eta = 8.829 x 222.39 / 0.8
        assertEquals(42671.695599, e.auxiliaryJ(), 1e-3); // 30 W x (222.39 + 1200) s
        assertEquals(48.203265, e.jouleJ(), 1e-3);        // I^2 r t (andamento + espera)
        assertEquals(45174.248882, e.chemicalJ(), 1e-3);
        assertEquals("Auxiliary (P_aux)", e.dominantComponent());

        // 72 % -> sobra 70.34 % ; 21 % -> sobra 19.34 % < 20 % -> regressar à estação
        TripEnergyEvaluator.Feasibility ok = evaluator.feasibility(72.0, e);
        TripEnergyEvaluator.Feasibility low = evaluator.feasibility(21.0, e);
        assertEquals(70.340158, ok.remainingPercent(), 1e-5);
        assertEquals("Continue / Complete Trip", ok.action());
        assertEquals(19.340158, low.remainingPercent(), 1e-5);
        assertEquals("Return to Base Station", low.action());
    }
}
