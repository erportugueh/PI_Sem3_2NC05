package pt.ipp.isep.dei.shoprobot.planning.fsiap.usfa02;

import java.util.List;

/**
 * Compartimento refrigerado de referência (80 L) e cálculo de P_cold para uma viagem.
 * É a fonte única do valor de P_cold consumido pela USFA01.
 */
public final class RefrigeratedCompartment {

    public static final double LENGTH_M = 0.50;
    public static final double WIDTH_M = 0.40;
    public static final double HEIGHT_M = 0.40;
    /** Fração do ar interior renovada em cada abertura de porta. */
    public static final double AIR_EXCHANGE_FRACTION_PER_OPENING = 0.50;
    /** Massa de produtos refrigerados de referência por viagem (kg). */
    public static final double REFERENCE_PRODUCT_MASS_KG = 10.0;
    /** Tecnologia escolhida para o robô (ver relatório USFA02). */
    public static final CoolingTechnology SELECTED_TECHNOLOGY = CoolingTechnology.COMPRESSOR;

    /** Viagem de referência: 60 min, metade sob clarabóia, 3 aberturas (2 lojas + entrega). */
    public static final double REFERENCE_TRIP_DURATION_S = 3600.0;
    public static final double REFERENCE_SKYLIGHT_FRACTION = 0.5;
    public static final int REFERENCE_DOOR_OPENINGS = 3;

    private final ThermalBalanceCalculator calc = new ThermalBalanceCalculator();

    public double volumeM3() {
        return calc.rectangularVolumeM3(LENGTH_M, WIDTH_M, HEIGHT_M);
    }

    public double areaM2() {
        return calc.rectangularSurfaceAreaM2(LENGTH_M, WIDTH_M, HEIGHT_M);
    }

    public double airExchangedPerOpeningM3() {
        return AIR_EXCHANGE_FRACTION_PER_OPENING * volumeM3();
    }

    /** Energia térmica total a remover numa viagem (paredes + clarabóia + portas + produtos). */
    public double tripThermalEnergyJ(double tripDurationS, double skylightTimeS, int doorOpenings,
                                     double productMassKg) {
        if (skylightTimeS < 0.0 || skylightTimeS > tripDurationS) {
            throw new IllegalArgumentException("skylightTimeS must be between 0 and tripDurationS.");
        }
        List<ThermalBalanceCalculator.WallSegmentThermal> segments = List.of(
                new ThermalBalanceCalculator.WallSegmentThermal(tripDurationS - skylightTimeS, false),
                new ThermalBalanceCalculator.WallSegmentThermal(skylightTimeS, true));
        double qProducts = calc.productCoolingHeatJ(productMassKg,
                ThermalBalanceCalculator.PRODUCT_LOADING_TEMP_C, ThermalBalanceCalculator.INTERIOR_TEMP_C);
        return calc.totalTripThermalEnergyJ(areaM2(), ThermalBalanceCalculator.AMBIENT_TEMP_C,
                ThermalBalanceCalculator.INTERIOR_TEMP_C, segments, doorOpenings,
                airExchangedPerOpeningM3(), qProducts);
    }

    /** P_cold médio (W elétricos) de uma viagem concreta. */
    public double tripCoolingPowerW(double tripDurationS, double skylightTimeS, int doorOpenings,
                                    double productMassKg, CoolingTechnology technology) {
        double q = tripThermalEnergyJ(tripDurationS, skylightTimeS, doorOpenings, productMassKg);
        return calc.coolingElectricalPowerW(q, tripDurationS, technology);
    }

    /** P_cold da viagem de referência (valor usado nos gráficos/CSV da USFA01). */
    public double referenceCoolingPowerW(CoolingTechnology technology) {
        return tripCoolingPowerW(REFERENCE_TRIP_DURATION_S,
                REFERENCE_SKYLIGHT_FRACTION * REFERENCE_TRIP_DURATION_S,
                REFERENCE_DOOR_OPENINGS, REFERENCE_PRODUCT_MASS_KG, technology);
    }

    /** Constante de tempo tau = R_tot C para uma dada massa de produtos. */
    public double timeConstantS(double productMassKg) {
        return calc.thermalTimeConstantS(areaM2(), calc.thermalCapacityJK(volumeM3(), productMassKg));
    }

    /** Tempo até T_max após falha de refrigeração, partindo de T_i. */
    public double timeToMaxTempS(double productMassKg) {
        return calc.timeToReachMaxTempS(ThermalBalanceCalculator.AMBIENT_TEMP_C,
                ThermalBalanceCalculator.INTERIOR_TEMP_C, ThermalBalanceCalculator.MAX_SAFE_TEMP_C,
                timeConstantS(productMassKg));
    }

    /** "Continue" ou "Call António" em caso de "Hardware failure". */
    public String failureAction(double productMassKg, double remainingDeliveryTimeS) {
        return calc.failureAction(ThermalBalanceCalculator.AMBIENT_TEMP_C,
                ThermalBalanceCalculator.INTERIOR_TEMP_C, ThermalBalanceCalculator.MAX_SAFE_TEMP_C,
                timeConstantS(productMassKg), remainingDeliveryTimeS);
    }
}
