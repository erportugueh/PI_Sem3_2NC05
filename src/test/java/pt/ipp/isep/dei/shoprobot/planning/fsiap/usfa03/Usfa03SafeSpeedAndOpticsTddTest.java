package pt.ipp.isep.dei.shoprobot.planning.fsiap.usfa03;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Casos verificados à mão no relatório (USFA03, Casos de Teste 4 a 6). */
class Usfa03SafeSpeedAndOpticsTddTest {

    private final BrakingAndDetectionCalculator calc = new BrakingAndDetectionCalculator();

    @Test
    void shouldMatchHandCalculatedMaxSafeSpeed() {
        // d = 3 - 1 = 2 m ; a = 60/35 = 1.714286 ; v = a(-t_r + sqrt(t_r^2 + 2d/a)) = 2.154353 m/s
        assertEquals(2.154353, calc.maxSafeSpeedMps(35.0, 0.0, SurfaceCondition.DRY, 3.0, 1.0), 1e-6);
        // refrigerado 45 kg + 25 kg, piso molhado: a = 60/70 = 0.857143 ; v = 1.612267 m/s
        assertEquals(1.612267, calc.maxSafeSpeedMps(45.0, 25.0, SurfaceCondition.WET, 3.0, 1.0), 1e-6);
        // margem >= alcance -> robô não pode andar
        assertEquals(0.0, calc.maxSafeSpeedMps(35.0, 0.0, SurfaceCondition.DRY, 1.0, 1.0), 1e-12);
    }

    @Test
    void shouldMatchHandCalculatedTimeOfFlight() {
        // d = c dt / 2 = 3e8 x 6.6667e-8 / 2 = 10 m
        assertEquals(10.0, calc.timeOfFlightDistanceM(2.0 * 10.0 / 3.0e8), 1e-9);
    }

    @Test
    void shouldMatchHandCalculatedSnellRefraction() {
        // sin(theta2) = (1.0/1.5) sin 30° = 1/3 -> theta2 = 19.4712°
        double theta2 = calc.snellRefractedAngleRad(1.0, Math.toRadians(30.0), 1.5);
        assertEquals(0.339837, theta2, 1e-6);
        assertEquals(19.471221, Math.toDegrees(theta2), 1e-6);
        // vidro -> ar a 60°: sin(theta2) = 1.5 x 0.866 > 1 -> reflexão interna total
        assertThrows(IllegalArgumentException.class,
                () -> calc.snellRefractedAngleRad(1.5, Math.toRadians(60.0), 1.0));
    }

    @Test
    void shouldMatchHandCalculatedGlassPaneReflection() {
        // R = 2 x 0.04 / 1.04 = 0.076923 ; T = 0.923077
        BrakingAndDetectionCalculator.OpticalGlassReflection pane = calc.glassPaneReflection(1.0, 1.5);
        assertEquals(0.076923, pane.reflectedFractionR0(), 1e-6);
        assertEquals(0.923077, pane.transmittedFractionT0(), 1e-6);
    }
}
