package pt.ipp.isep.dei.shoprobot.planning.fsiap.usfa02;

import java.util.List;

public class ThermalBalanceCalculator {

    public static final double POLYURETHANE_CONDUCTIVITY_W_MK = 0.025;
    public static final double INSULATION_THICKNESS_M = 0.03;
    public static final double INTERIOR_CONVECTION_W_M2K = 5.0;
    public static final double EXTERIOR_CONVECTION_W_M2K = 10.0;

    public static final double AMBIENT_TEMP_C = 22.0;
    public static final double INTERIOR_TEMP_C = 4.0;
    public static final double MAX_SAFE_TEMP_C = 8.0;

    public static final double AIR_DENSITY_KG_M3 = 1.2;
    public static final double AIR_SPECIFIC_HEAT_J_KGK = 1005.0;
    public static final double SOLAR_IRRADIANCE_W_M2 = 300.0;
    public static final double BODY_ABSORPTIVITY = 0.3;
    /** Calor específico de produtos refrigerados (laticínios/carne/peixe acima da congelação: 3.0-3.9 kJ/(kg K)). */
    public static final double PRODUCT_SPECIFIC_HEAT_J_KGK = 3500.0;
    /** Temperatura dos produtos ao serem carregados (limite T_max, hipótese conservativa). */
    public static final double PRODUCT_LOADING_TEMP_C = 8.0;

    public record WallSegmentThermal(double durationS, boolean underSkylight) {}

    public record LayerResistanceBreakdown(
            double interiorConvectionKW,
            double insulationConductionKW,
            double exteriorConvectionKW,
            double totalResistanceKW
    ) {}

    public double rectangularVolumeM3(double lengthM, double widthM, double heightM) {
        validatePositive(lengthM, "lengthM");
        validatePositive(widthM, "widthM");
        validatePositive(heightM, "heightM");
        return lengthM * widthM * heightM;
    }

    public double rectangularSurfaceAreaM2(double lengthM, double widthM, double heightM) {
        validatePositive(lengthM, "lengthM");
        validatePositive(widthM, "widthM");
        validatePositive(heightM, "heightM");
        return 2.0 * (lengthM * widthM + lengthM * heightM + widthM * heightM);
    }

    public LayerResistanceBreakdown resistanceBreakdownKW(double areaM2) {
        validatePositive(areaM2, "areaM2");
        double rIn = 1.0 / (INTERIOR_CONVECTION_W_M2K * areaM2);
        double rCond = INSULATION_THICKNESS_M / (POLYURETHANE_CONDUCTIVITY_W_MK * areaM2);
        double rOut = 1.0 / (EXTERIOR_CONVECTION_W_M2K * areaM2);
        double rTot = rIn + rCond + rOut;
        return new LayerResistanceBreakdown(rIn, rCond, rOut, rTot);
    }

    public double totalThermalResistanceKW(double areaM2) {
        return resistanceBreakdownKW(areaM2).totalResistanceKW();
    }

    public double solAirTemperatureC(double ambientTempC) {
        return ambientTempC + (BODY_ABSORPTIVITY * SOLAR_IRRADIANCE_W_M2) / EXTERIOR_CONVECTION_W_M2K;
    }

    public double wallHeatTransferW(double areaM2, double ambientTempC, double interiorTempC, boolean underSkylight) {
        double rTot = totalThermalResistanceKW(areaM2);
        double outerTempC = underSkylight ? solAirTemperatureC(ambientTempC) : ambientTempC;
        return (outerTempC - interiorTempC) / rTot;
    }

    public double doorOpeningHeatJ(double exchangedAirVolumeM3, double ambientTempC, double interiorTempC) {
        validateNonNegative(exchangedAirVolumeM3, "exchangedAirVolumeM3");
        return AIR_DENSITY_KG_M3 * exchangedAirVolumeM3 * AIR_SPECIFIC_HEAT_J_KGK * (ambientTempC - interiorTempC);
    }

    public double totalTripThermalEnergyJ(double areaM2,
                                          double ambientTempC,
                                          double interiorTempC,
                                          List<WallSegmentThermal> segments,
                                          int doorOpeningsCount,
                                          double exchangedAirVolumePerOpeningM3,
                                          double productCoolingHeatJ) {
        if (doorOpeningsCount < 0) {
            throw new IllegalArgumentException("doorOpeningsCount cannot be negative.");
        }
        validateNonNegative(productCoolingHeatJ, "productCoolingHeatJ");

        double wallEnergyJ = 0.0;
        if (segments != null) {
            for (WallSegmentThermal seg : segments) {
                validateNonNegative(seg.durationS(), "durationS");
                double qDot = wallHeatTransferW(areaM2, ambientTempC, interiorTempC, seg.underSkylight());
                wallEnergyJ += qDot * seg.durationS();
            }
        }

        double doorsEnergyJ = doorOpeningsCount * doorOpeningHeatJ(exchangedAirVolumePerOpeningM3, ambientTempC, interiorTempC);
        return wallEnergyJ + doorsEnergyJ + productCoolingHeatJ;
    }

    /**
     * Calor sensível a retirar aos produtos refrigerados carregados: Q = m c (T_carga - T_i).
     * Se os produtos já estiverem à temperatura interior (ou abaixo), não há carga adicional.
     */
    public double productCoolingHeatJ(double productMassKg, double loadingTempC, double interiorTempC) {
        validateNonNegative(productMassKg, "productMassKg");
        double deltaT = Math.max(0.0, loadingTempC - interiorTempC);
        return productMassKg * PRODUCT_SPECIFIC_HEAT_J_KGK * deltaT;
    }

    /**
     * Capacidade térmica efetiva do conteúdo do compartimento: C = rho V_ar c_p + m_prod c_prod.
     * A capacidade da estrutura interior (forro) é desprezada, o que é conservativo (tau menor).
     */
    public double thermalCapacityJK(double airVolumeM3, double productMassKg) {
        validateNonNegative(airVolumeM3, "airVolumeM3");
        validateNonNegative(productMassKg, "productMassKg");
        return AIR_DENSITY_KG_M3 * airVolumeM3 * AIR_SPECIFIC_HEAT_J_KGK
                + productMassKg * PRODUCT_SPECIFIC_HEAT_J_KGK;
    }

    public double coolingElectricalPowerW(double totalThermalEnergyJ, double tripDurationS, CoolingTechnology technology) {
        validateNonNegative(totalThermalEnergyJ, "totalThermalEnergyJ");
        validatePositive(tripDurationS, "tripDurationS");
        double averageThermalPowerW = totalThermalEnergyJ / tripDurationS;
        return averageThermalPowerW / technology.getCop();
    }

    public double thermalTimeConstantS(double areaM2, double thermalCapacityJK) {
        validateNonNegative(thermalCapacityJK, "thermalCapacityJK");
        return totalThermalResistanceKW(areaM2) * thermalCapacityJK;
    }

    public double temperatureAfterFailureC(double ambientTempC, double initialTempC, double elapsedS, double tauS) {
        validateNonNegative(elapsedS, "elapsedS");
        validatePositive(tauS, "tauS");
        return ambientTempC - (ambientTempC - initialTempC) * Math.exp(-elapsedS / tauS);
    }

    public double timeToReachMaxTempS(double ambientTempC, double initialTempC, double maxTempC, double tauS) {
        validatePositive(tauS, "tauS");
        if (initialTempC >= maxTempC) {
            return 0.0;
        }
        if (ambientTempC <= maxTempC) {
            return Double.POSITIVE_INFINITY;
        }
        double ratio = (ambientTempC - maxTempC) / (ambientTempC - initialTempC);
        return -tauS * Math.log(ratio);
    }

    public String failureAction(double ambientTempC, double initialTempC, double maxTempC,
                                double tauS, double remainingDeliveryTimeS) {
        validateNonNegative(remainingDeliveryTimeS, "remainingDeliveryTimeS");
        double tMaxS = timeToReachMaxTempS(ambientTempC, initialTempC, maxTempC, tauS);
        return tMaxS >= remainingDeliveryTimeS ? "Continue" : "Call António";
    }

    private void validatePositive(double value, String name) {
        if (value <= 0.0) {
            throw new IllegalArgumentException(name + " must be positive.");
        }
    }

    private void validateNonNegative(double value, String name) {
        if (value < 0.0) {
            throw new IllegalArgumentException(name + " cannot be negative.");
        }
    }
}