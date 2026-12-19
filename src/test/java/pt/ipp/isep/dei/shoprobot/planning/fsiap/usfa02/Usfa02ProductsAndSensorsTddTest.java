package pt.ipp.isep.dei.shoprobot.planning.fsiap.usfa02;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Casos verificados à mão no relatório (USFA02, Casos de Teste 4 a 6). */
class Usfa02ProductsAndSensorsTddTest {

    private final ThermalBalanceCalculator calc = new ThermalBalanceCalculator();
    private final RefrigeratedCompartment comp = new RefrigeratedCompartment();

    @Test
    void shouldMatchHandCalculatedProductHeatAndThermalCapacity() {
        // Q = 10 x 3500 x (8 - 4) = 140000 J ; C = 1.2 x 0.08 x 1005 + 10 x 3500 = 35096.48 J/K
        assertEquals(140000.0, calc.productCoolingHeatJ(10.0, 8.0, 4.0), 1e-9);
        assertEquals(0.0, calc.productCoolingHeatJ(10.0, 4.0, 4.0), 1e-9);
        assertEquals(35096.48, calc.thermalCapacityJK(0.08, 10.0), 1e-9);
    }

    @Test
    void shouldMatchHandCalculatedReferenceCoolingPower() {
        // Q = 1800x13.44 + 1800x20.16 + 3x868.32 + 140000 = 203084.96 J ; /3600 s = 56.4125 W
        assertEquals(203084.96, comp.tripThermalEnergyJ(3600.0, 1800.0, 3, 10.0), 1e-6);
        assertEquals(28.206244, comp.referenceCoolingPowerW(CoolingTechnology.COMPRESSOR), 1e-5);
        assertEquals(112.824978, comp.referenceCoolingPowerW(CoolingTechnology.PELTIER), 1e-5);
    }

    @Test
    void shouldMatchHandCalculatedFailureTimesWithProducts() {
        // tau = 1.3392857 x 35096.48 = 47004.21 s ; t_max = -tau ln(14/18) = 11812.84 s
        assertEquals(47004.214286, comp.timeConstantS(10.0), 1e-4);
        assertEquals(11812.837240, comp.timeToMaxTempS(10.0), 1e-4);
        // 1 kg: tau = 4816.71 s ; t_max = 1210.51 s
        assertEquals(1210.509797, comp.timeToMaxTempS(1.0), 1e-4);
        assertEquals("Continue", comp.failureAction(1.0, 1033.7));
        assertEquals("Call António", comp.failureAction(1.0, 1510.7));
    }

    @Test
    void shouldParseGthAndApplyMovingMedian() {
        GthSensorComparator gth = new GthSensorComparator();
        assertEquals(5.5, gth.parseTemperatureC("{\"hum\":45, \"temp\":5.5}"), 1e-12);

        // A leitura espúria de 30 °C é eliminada pela mediana de 3 amostras
        double[] filtered = gth.movingMedian(new double[]{4, 4, 30, 5, 5}, 3);
        assertArrayEquals(new double[]{4, 4, 4, 5, 5}, filtered, 1e-12);
    }

    @Test
    void shouldCompareGthReadingsWithModel() {
        GthSensorComparator gth = new GthSensorComparator();
        // t = 0 s: modelo = 4 °C ; leitura 4 °C -> desvio 0 ; t = 10 s com tau = 10 s:
        // T = 22 - 18 e^-1 = 15.3782 °C ; mediana(4, 16) = 10 -> desvio -5.3782 °C
        List<GthSensorComparator.Comparison> rows = gth.compare(
                List.of("{\"hum\":40, \"temp\":4}", "{\"hum\":40, \"temp\":16}"), 10.0, 3, 22.0, 4.0, 10.0);
        assertEquals(0.0, rows.get(0).residualC(), 1e-9);
        assertEquals(15.378170, rows.get(1).modelC(), 1e-6);
        assertEquals(-5.378170, rows.get(1).residualC(), 1e-6);
        assertEquals(5.378170, gth.maxAbsResidualC(rows), 1e-6);
    }
}
