package pt.ipp.isep.dei.shoprobot.planning.fsiap.usfa01;

/**
 * Balanço energético de uma viagem completa (USFA01):
 * E_trip = sum(P_el d_i / v) + (P_aux + P_cold) t_wait, mais as perdas de Joule no pack,
 * e verificação da reserva mínima de 20 % no regresso à estação.
 */
public class TripEnergyEvaluator {

    public record EnergyBreakdown(double tractionJ, double auxiliaryJ, double coolingJ, double jouleJ,
                                  double movingTimeS, double waitTimeS) {

        /** Energia elétrica entregue ao robô (sem perdas internas da bateria). */
        public double deliveredJ() {
            return tractionJ + auxiliaryJ + coolingJ;
        }

        /** Energia química retirada à bateria: E_chem = E_trip + E_Joule. */
        public double chemicalJ() {
            return deliveredJ() + jouleJ;
        }

        public String dominantComponent() {
            double max = Math.max(Math.max(tractionJ, auxiliaryJ), Math.max(coolingJ, jouleJ));
            if (max == auxiliaryJ) {
                return "Auxiliary (P_aux)";
            }
            if (max == coolingJ) {
                return "Cooling (P_cold)";
            }
            if (max == tractionJ) {
                return "Traction";
            }
            return "Joule losses";
        }
    }

    public record Feasibility(double initialEnergyJ, double consumedJ, double remainingJ,
                              double remainingPercent, String action) {}

    private final EnergyModelCalculator energy = new EnergyModelCalculator();
    private final BatteryPackModel battery;

    public TripEnergyEvaluator(BatteryPackModel battery) {
        this.battery = battery;
    }

    public EnergyBreakdown evaluate(double robotMassKg, double loadMassKg, FloorType floor, double speedMps,
                                    double coolingPowerW, DeliveryTripPlanner.TripProfile trip) {
        double movingTimeS = trip.movingTimeS(speedMps);
        double waitTimeS = trip.waitTimeS();

        double fRr = energy.rollingResistanceForceN(robotMassKg, loadMassKg, floor);
        double tractionJ = fRr * trip.distanceM() / EnergyModelCalculator.MOTOR_EFFICIENCY;
        double auxJ = EnergyModelCalculator.AUXILIARY_POWER_W * (movingTimeS + waitTimeS);
        double coolJ = coolingPowerW * (movingTimeS + waitTimeS);

        double pMoving = energy.electricalPowerW(robotMassKg, loadMassKg, speedMps, floor, coolingPowerW);
        double pWaiting = EnergyModelCalculator.AUXILIARY_POWER_W + coolingPowerW;
        double jouleJ = battery.jouleLossPowerW(pMoving) * movingTimeS
                + battery.jouleLossPowerW(pWaiting) * waitTimeS;

        return new EnergyBreakdown(tractionJ, auxJ, coolJ, jouleJ, movingTimeS, waitTimeS);
    }

    /** Energia inicial = SoC x E_pack,max; viável se E_rem >= 20 % E_pack,max. */
    public Feasibility feasibility(double batteryPercent, EnergyBreakdown breakdown) {
        if (batteryPercent < 0.0 || batteryPercent > 100.0) {
            throw new IllegalArgumentException("Battery percentage must be between 0 and 100.");
        }
        double initialJ = batteryPercent / 100.0 * battery.maxEnergyJ();
        double consumedJ = breakdown.chemicalJ();
        double remainingJ = initialJ - consumedJ;
        return new Feasibility(initialJ, consumedJ, remainingJ,
                100.0 * remainingJ / battery.maxEnergyJ(),
                battery.recommendedAction(initialJ, consumedJ));
    }
}
