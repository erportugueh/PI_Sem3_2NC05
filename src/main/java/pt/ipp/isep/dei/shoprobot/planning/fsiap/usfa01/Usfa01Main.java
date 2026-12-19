package pt.ipp.isep.dei.shoprobot.planning.fsiap.usfa01;

import pt.ipp.isep.dei.shoprobot.planning.fsiap.data.Uslp18Data;
import pt.ipp.isep.dei.shoprobot.planning.fsiap.usfa02.RefrigeratedCompartment;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class Usfa01Main {

    private static final double[] SPEEDS_MPS = {0.5, 1.0, 1.5};
    private static final double[] LOADS_KG = {0.0, 5.0, 10.0, 15.0, 20.0, 25.0, 30.0};
    /** P_cold elétrico da viagem de referência calculado pela USFA02 (compressor, COP = 2.0). */
    private static final double SAMPLE_COOLING_POWER_W =
            new RefrigeratedCompartment().referenceCoolingPowerW(RefrigeratedCompartment.SELECTED_TECHNOLOGY);

    /** Condições das viagens reais (USLP18): piso de vinil, 1.0 m/s, carga = capacidade máxima do robô. */
    private static final FloorType TRIP_FLOOR = FloorType.VINYL;
    private static final double TRIP_SPEED_MPS = 1.0;
    private static final Path USLP18_DIR = Path.of("data", "uslp18");

    public static void main(String[] args) throws Exception {
        EnergyModelCalculator energyCalc = new EnergyModelCalculator();
        Path outDir = Path.of("output", "usfa01");
        Files.createDirectories(outDir);

        // 1. Gráficos SVG detalhados: Energia por metro (J/m) vs. Carga (kg) para 3 pisos x 3 velocidades
        writeMultiConditionSvg(
                outDir.resolve("usfa01-energy-per-meter-standard.svg"),
                energyCalc,
                false,
                0.0,
                true,
                "USFA01: Energia por Metro vs. Carga — Robô Standard (m_r = 35 kg, P_cold = 0 W)"
        );

        writeMultiConditionSvg(
                outDir.resolve("usfa01-energy-per-meter-refrigerated.svg"),
                energyCalc,
                true,
                SAMPLE_COOLING_POWER_W,
                true,
                String.format(Locale.US,
                        "USFA01: Energia por Metro vs. Carga — Robô Refrigerado (m_r = 45 kg, P_cold = %.0f W)",
                        SAMPLE_COOLING_POWER_W)
        );

        // 2. Gráfico SVG adicional: Potência elétrica (W) vs. Carga (kg) para o robô standard
        writeMultiConditionSvg(
                outDir.resolve("usfa01-electrical-power-standard.svg"),
                energyCalc,
                false,
                0.0,
                false,
                "USFA01: Potência Elétrica vs. Carga — Robô Standard (m_r = 35 kg, P_cold = 0 W)"
        );

        // 3. CSV completo de calibração por tipo de passo (NFR03 / Robot Control App)
        writeFullCalibrationCsv(
                outDir.resolve("usfa01-step-energy-calibration.csv"),
                energyCalc,
                SAMPLE_COOLING_POWER_W
        );

        // 4. Viagens reais (USLP18): segmentos, esperas, P_cold da USFA02, bateria e reserva de 20 %
        List<TripResult> trips = evaluateRealTrips(Uslp18Data.load(USLP18_DIR));
        writeTripEnergyCsv(outDir.resolve("usfa01-trip-energy.csv"), trips);
        writeTripEnergySvg(outDir.resolve("usfa01-trip-energy-breakdown.svg"), trips);

        System.out.println("Artefactos USFA01 completos gerados em: " + outDir.toAbsolutePath());
    }

    record TripResult(Uslp18Data.SubOrder subOrder, Uslp18Data.Robot robot,
                      DeliveryTripPlanner.TripProfile profile, double robotMassKg, double loadKg,
                      double coolingPowerW, TripEnergyEvaluator.EnergyBreakdown energy,
                      TripEnergyEvaluator.Feasibility feasibility) {}

    static List<TripResult> evaluateRealTrips(Uslp18Data data) {
        DeliveryTripPlanner planner = new DeliveryTripPlanner();
        BatteryPackModel battery = new BatteryPackModel();
        TripEnergyEvaluator evaluator = new TripEnergyEvaluator(battery);
        RefrigeratedCompartment compartment = new RefrigeratedCompartment();
        Uslp18Data.Stop elevator = data.elevatorLocation();

        List<TripResult> results = new ArrayList<>();
        for (Uslp18Data.SubOrder so : data.subOrders()) {
            Uslp18Data.Robot robot = data.robots().get(so.robotId());
            Uslp18Data.Station st = data.stations().get(robot.stationId());
            Uslp18Data.Stop station = new Uslp18Data.Stop(Uslp18Data.StopType.STATION, st.name(),
                    st.level(), st.longitude(), st.latitude());
            DeliveryTripPlanner.TripProfile profile = planner.buildRoundTrip(station, so.stops(), elevator);

            double mR = robot.hasCooling()
                    ? EnergyModelCalculator.REFRIGERATED_ROBOT_MASS_KG
                    : EnergyModelCalculator.STANDARD_ROBOT_MASS_KG;
            double load = Math.min(robot.maxWeightKg(), EnergyModelCalculator.MAX_LOAD_KG);
            double pCold = 0.0;
            if (robot.hasCooling()) {
                double duration = profile.durationS(TRIP_SPEED_MPS);
                double skylight = RefrigeratedCompartment.REFERENCE_SKYLIGHT_FRACTION
                        * profile.movingTimeS(TRIP_SPEED_MPS);
                pCold = compartment.tripCoolingPowerW(duration, skylight, profile.doorOpenings(),
                        RefrigeratedCompartment.REFERENCE_PRODUCT_MASS_KG,
                        RefrigeratedCompartment.SELECTED_TECHNOLOGY);
            }
            TripEnergyEvaluator.EnergyBreakdown e =
                    evaluator.evaluate(mR, load, TRIP_FLOOR, TRIP_SPEED_MPS, pCold, profile);
            results.add(new TripResult(so, robot, profile, mR, load, pCold, e,
                    evaluator.feasibility(robot.batteryPercent(), e)));
        }
        return results;
    }

    private static void writeTripEnergyCsv(Path csvPath, List<TripResult> trips) throws Exception {
        double eMax = new BatteryPackModel().maxEnergyJ();
        StringBuilder sb = new StringBuilder();
        sb.append("order_id,sub_order_id,robot_id,refrigerated,robot_mass_kg,load_kg,distance_m,")
          .append("moving_time_s,wait_time_s,shop_visits,level_changes,door_openings,p_cold_w,")
          .append("traction_j,auxiliary_j,cooling_j,joule_j,total_chemical_j,total_wh,")
          .append("dominant_component,initial_soc_percent,final_soc_percent,min_departure_soc_percent,action\n");
        for (TripResult t : trips) {
            TripEnergyEvaluator.EnergyBreakdown e = t.energy();
            double usedPct = 100.0 * e.chemicalJ() / eMax;
            sb.append(String.format(Locale.US,
                    "%s,%s,%s,%b,%.1f,%.1f,%.2f,%.1f,%.1f,%d,%d,%d,%.4f,%.1f,%.1f,%.1f,%.1f,%.1f,%.2f,%s,%.1f,%.2f,%.2f,%s\n",
                    t.subOrder().orderId(), t.subOrder().subOrderId(), t.robot().robotId(), t.robot().hasCooling(),
                    t.robotMassKg(), t.loadKg(), t.profile().distanceM(), e.movingTimeS(), e.waitTimeS(),
                    t.profile().shopVisits(), t.profile().levelChanges(), t.profile().doorOpenings(),
                    t.coolingPowerW(), e.tractionJ(), e.auxiliaryJ(), e.coolingJ(), e.jouleJ(), e.chemicalJ(),
                    e.chemicalJ() / 3600.0, e.dominantComponent(), t.robot().batteryPercent(),
                    t.feasibility().remainingPercent(),
                    100.0 * BatteryPackModel.MIN_RESERVE_FRACTION + usedPct, t.feasibility().action()));
        }
        Files.writeString(csvPath, sb.toString(), StandardCharsets.UTF_8);
    }

    /** Barras empilhadas: energia (Wh) por componente em cada sub-encomenda. */
    private static void writeTripEnergySvg(Path svgPath, List<TripResult> trips) throws Exception {
        int width = 980;
        int height = 560;
        int ml = 85;
        int mr = 210;
        int mt = 60;
        int mb = 110;
        int pw = width - ml - mr;
        int ph = height - mt - mb;
        String[] names = {"Tração", "Auxiliar (P_aux)", "Refrigeração (P_cold)", "Perdas Joule"};
        String[] colors = {"#1f77b4", "#ff7f0e", "#2ca02c", "#d62728"};

        double maxWh = 0.0;
        for (TripResult t : trips) {
            maxWh = Math.max(maxWh, t.energy().chemicalJ() / 3600.0);
        }
        double yMax = Math.max(10.0, Math.ceil(maxWh / 10.0) * 10.0);

        StringBuilder svg = new StringBuilder();
        svg.append(String.format(Locale.US,
                "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"%d\" height=\"%d\" viewBox=\"0 0 %d %d\">\n",
                width, height, width, height));
        svg.append("<rect width=\"100%\" height=\"100%\" fill=\"#ffffff\"/>\n");
        svg.append(String.format(Locale.US,
                "<text x=\"%.1f\" y=\"32\" font-family=\"Arial, sans-serif\" font-size=\"15\" font-weight=\"bold\" "
                + "text-anchor=\"middle\" fill=\"#111111\">%s</text>\n", ml + pw / 2.0,
                escapeXml(String.format(Locale.US,
                        "USFA01: Energia por viagem (USLP18) — v = %.1f m/s, piso %s, ida e volta à estação",
                        TRIP_SPEED_MPS, TRIP_FLOOR.getLabel()))));

        for (int i = 0; i <= 5; i++) {
            double val = yMax / 5 * i;
            double y = mt + ph - val / yMax * ph;
            svg.append(String.format(Locale.US,
                    "<line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#e2e2e2\"/>\n", ml, y, ml + pw, y));
            svg.append(String.format(Locale.US,
                    "<text x=\"%d\" y=\"%.1f\" font-family=\"Arial, sans-serif\" font-size=\"12\" text-anchor=\"end\">%.0f</text>\n",
                    ml - 10, y + 4, val));
        }

        double slot = (double) pw / trips.size();
        double barW = slot * 0.6;
        for (int i = 0; i < trips.size(); i++) {
            TripEnergyEvaluator.EnergyBreakdown e = trips.get(i).energy();
            double[] parts = {e.tractionJ(), e.auxiliaryJ(), e.coolingJ(), e.jouleJ()};
            double x = ml + i * slot + (slot - barW) / 2.0;
            double yBase = mt + ph;
            for (int k = 0; k < parts.length; k++) {
                double h = parts[k] / 3600.0 / yMax * ph;
                yBase -= h;
                svg.append(String.format(Locale.US,
                        "<rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.2f\" fill=\"%s\"/>\n",
                        x, yBase, barW, h, colors[k]));
            }
            String label = trips.get(i).subOrder().subOrderId() + " (" + trips.get(i).robot().robotId()
                    + (trips.get(i).robot().hasCooling() ? ", refr." : "") + ")";
            double cx = x + barW / 2.0;
            svg.append(String.format(Locale.US,
                    "<text x=\"%.1f\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"10\" "
                    + "text-anchor=\"end\" transform=\"rotate(-45 %.1f %d)\">%s</text>\n",
                    cx, mt + ph + 14, cx, mt + ph + 14, escapeXml(label)));
        }

        svg.append(String.format(Locale.US,
                "<line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#000\" stroke-width=\"1.5\"/>\n",
                ml, mt + ph, ml + pw, mt + ph));
        svg.append(String.format(Locale.US,
                "<line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#000\" stroke-width=\"1.5\"/>\n",
                ml, mt, ml, mt + ph));
        svg.append(String.format(Locale.US,
                "<text x=\"%.1f\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"13\" font-weight=\"bold\" "
                + "text-anchor=\"middle\">Sub-encomenda (robô)</text>\n", ml + pw / 2.0, height - 12));
        svg.append(String.format(Locale.US,
                "<text x=\"24\" y=\"%.1f\" font-family=\"Arial, sans-serif\" font-size=\"13\" font-weight=\"bold\" "
                + "text-anchor=\"middle\" transform=\"rotate(-90 24 %.1f)\">Energia retirada à bateria, E (W·h; 1 W·h = 3600 J)</text>\n",
                mt + ph / 2.0, mt + ph / 2.0));

        int legX = ml + pw + 18;
        svg.append(String.format(Locale.US,
                "<text x=\"%d\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"13\" font-weight=\"bold\">Componente</text>\n",
                legX, mt + 10));
        for (int k = 0; k < names.length; k++) {
            int y = mt + 34 + k * 24;
            svg.append(String.format(Locale.US,
                    "<rect x=\"%d\" y=\"%d\" width=\"16\" height=\"12\" fill=\"%s\"/>\n", legX, y - 10, colors[k]));
            svg.append(String.format(Locale.US,
                    "<text x=\"%d\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"11\">%s</text>\n",
                    legX + 22, y, escapeXml(names[k])));
        }
        svg.append(String.format(Locale.US,
                "<text x=\"%d\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"11\">Carga = máx. do robô (25 kg)</text>\n",
                legX, mt + 150));
        svg.append(String.format(Locale.US,
                "<text x=\"%d\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"11\">P_cold: USFA02, compressor</text>\n",
                legX, mt + 168));
        svg.append("</svg>\n");
        Files.writeString(svgPath, svg.toString(), StandardCharsets.UTF_8);
    }

    private static void writeMultiConditionSvg(Path outputPath,
                                               EnergyModelCalculator calc,
                                               boolean refrigerated,
                                               double coolingPowerW,
                                               boolean energyPerMeterMetric,
                                               String title) throws Exception {
        double robotMassKg = refrigerated
                ? EnergyModelCalculator.REFRIGERATED_ROBOT_MASS_KG
                : EnergyModelCalculator.STANDARD_ROBOT_MASS_KG;

        int width = 980;
        int height = 540;
        int ml = 85;
        int mr = 255;
        int mt = 60;
        int mb = 75;
        int pw = width - ml - mr;
        int ph = height - mt - mb;

        FloorType[] floors = FloorType.values();
        String[] floorColors = {"#1f77b4", "#ff7f0e", "#2ca02c"};

        // Calcular máximo para escalar o eixo Y em múltiplos de 20
        double maxVal = 0.0;
        for (FloorType floor : floors) {
            for (double v : SPEEDS_MPS) {
                for (double mc : LOADS_KG) {
                    double val = energyPerMeterMetric
                            ? calc.energyPerMeterJPerM(robotMassKg, mc, v, floor, coolingPowerW)
                            : calc.electricalPowerW(robotMassKg, mc, v, floor, coolingPowerW);
                    if (val > maxVal) {
                        maxVal = val;
                    }
                }
            }
        }
        double yMax = Math.max(20.0, Math.ceil(maxVal / 20.0) * 20.0);
        int yTicks = 6;

        StringBuilder svg = new StringBuilder();
        svg.append(String.format(Locale.US,
                "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"%d\" height=\"%d\" viewBox=\"0 0 %d %d\">\n",
                width, height, width, height));
        svg.append("<rect width=\"100%\" height=\"100%\" fill=\"#ffffff\"/>\n");
        svg.append(String.format(Locale.US,
                "<text x=\"%.1f\" y=\"32\" font-family=\"Arial, sans-serif\" font-size=\"15\" font-weight=\"bold\" " +
                "text-anchor=\"middle\" fill=\"#111111\">%s</text>\n",
                ml + pw / 2.0, escapeXml(title)));

        // Grelha horizontal e valores numéricos no eixo Y (SI)
        for (int i = 0; i <= yTicks; i++) {
            double yVal = (yMax / yTicks) * i;
            double yPx = mt + ph - (yVal / yMax) * ph;
            svg.append(String.format(Locale.US,
                    "<line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#e2e2e2\" stroke-width=\"1\"/>\n",
                    ml, yPx, ml + pw, yPx));
            svg.append(String.format(Locale.US,
                    "<text x=\"%d\" y=\"%.1f\" font-family=\"Arial, sans-serif\" font-size=\"12\" " +
                    "text-anchor=\"end\" fill=\"#333333\">%.0f</text>\n",
                    ml - 10, yPx + 4.0, yVal));
        }

        // Grelha vertical e valores numéricos no eixo X (SI)
        for (double mc : LOADS_KG) {
            double xPx = ml + (mc / 30.0) * pw;
            svg.append(String.format(Locale.US,
                    "<line x1=\"%.1f\" y1=\"%d\" x2=\"%.1f\" y2=\"%d\" stroke=\"#f2f2f2\" stroke-width=\"1\"/>\n",
                    xPx, mt, xPx, mt + ph));
            svg.append(String.format(Locale.US,
                    "<text x=\"%.1f\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"12\" " +
                    "text-anchor=\"middle\" fill=\"#333333\">%.0f</text>\n",
                    xPx, mt + ph + 22, mc));
        }

        // Eixos principais
        svg.append(String.format(Locale.US,
                "<line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#000000\" stroke-width=\"1.5\"/>\n",
                ml, mt + ph, ml + pw, mt + ph));
        svg.append(String.format(Locale.US,
                "<line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#000000\" stroke-width=\"1.5\"/>\n",
                ml, mt, ml, mt + ph));

        // Rótulos dos eixos em unidades SI
        String yAxisLabel = energyPerMeterMetric
                ? "Energia por metro, e_m (J/m)"
                : "Potência elétrica, P_el (W)";
        svg.append(String.format(Locale.US,
                "<text x=\"%.1f\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"13\" font-weight=\"bold\" " +
                "text-anchor=\"middle\" fill=\"#111111\">Massa da carga, m_c (kg)</text>\n",
                ml + pw / 2.0, height - 20));
        svg.append(String.format(Locale.US,
                "<text x=\"24\" y=\"%.1f\" font-family=\"Arial, sans-serif\" font-size=\"13\" font-weight=\"bold\" " +
                "text-anchor=\"middle\" fill=\"#111111\" transform=\"rotate(-90 24 %.1f)\">%s</text>\n",
                mt + ph / 2.0, mt + ph / 2.0, escapeXml(yAxisLabel)));

        // Legenda à direita
        int legX = ml + pw + 18;
        int legY = mt + 10;
        svg.append(String.format(Locale.US,
                "<text x=\"%d\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"13\" font-weight=\"bold\" " +
                "fill=\"#111111\">Condições (Piso, Velocidade)</text>\n",
                legX, legY));

        int seriesIdx = 0;
        for (int f = 0; f < floors.length; f++) {
            for (double v : SPEEDS_MPS) {
                StringBuilder pts = new StringBuilder();
                for (double mc : LOADS_KG) {
                    double val = energyPerMeterMetric
                            ? calc.energyPerMeterJPerM(robotMassKg, mc, v, floors[f], coolingPowerW)
                            : calc.electricalPowerW(robotMassKg, mc, v, floors[f], coolingPowerW);
                    double xPx = ml + (mc / 30.0) * pw;
                    double yPx = mt + ph - (val / yMax) * ph;
                    pts.append(String.format(Locale.US, "%.1f,%.1f ", xPx, yPx));
                }

                String dashAttr = dashPatternForSpeed(v);
                svg.append(String.format(Locale.US,
                        "<polyline fill=\"none\" stroke=\"%s\" stroke-width=\"2.2\"%s points=\"%s\"/>\n",
                        floorColors[f], dashAttr, pts.toString().trim()));

                int itemY = legY + 24 + seriesIdx * 24;
                svg.append(String.format(Locale.US,
                        "<line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"%s\" stroke-width=\"2.5\"%s/>\n",
                        legX, itemY - 4, legX + 24, itemY - 4, floorColors[f], dashAttr));
                svg.append(String.format(Locale.US,
                        "<text x=\"%d\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"11\" fill=\"#222222\">" +
                        "%s (C_rr=%.3f), v=%.1f m/s</text>\n",
                        legX + 30, itemY, floors[f].getLabel(), floors[f].getCrr(), v));
                seriesIdx++;
            }
        }

        svg.append("</svg>\n");
        Files.writeString(outputPath, svg.toString(), StandardCharsets.UTF_8);
    }

    private static void writeFullCalibrationCsv(Path csvPath,
                                               EnergyModelCalculator calc,
                                               double sampleCoolingPowerW) throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("robot_type,floor_type,c_rr,speed_m_s,load_kg,moving_power_w,moving_energy_j_per_m,")
          .append("stationary_power_w,pause_shop_10min_energy_j,delivery_stop_10min_energy_j,elevator_change_5min_energy_j\n");

        Object[][] robots = {
                {"standard", EnergyModelCalculator.STANDARD_ROBOT_MASS_KG, 0.0},
                {"refrigerated", EnergyModelCalculator.REFRIGERATED_ROBOT_MASS_KG, sampleCoolingPowerW}
        };
        double[] sampleLoads = {0.0, 15.0, 30.0};

        for (Object[] robot : robots) {
            String robotType = (String) robot[0];
            double mR = (double) robot[1];
            double pCold = (double) robot[2];

            for (FloorType floor : FloorType.values()) {
                for (double v : SPEEDS_MPS) {
                    for (double mC : sampleLoads) {
                        double pMov = calc.electricalPowerW(mR, mC, v, floor, pCold);
                        double ePerM = calc.energyPerMeterJPerM(mR, mC, v, floor, pCold);
                        double pStat = EnergyModelCalculator.AUXILIARY_POWER_W + pCold;

                        sb.append(String.format(Locale.US,
                                "%s,%s,%.3f,%.1f,%.1f,%.4f,%.4f,%.4f,%.2f,%.2f,%.2f\n",
                                robotType, floor.getLabel(), floor.getCrr(), v, mC,
                                pMov, ePerM, pStat, pStat * 600.0, pStat * 600.0, pStat * 300.0));
                    }
                }
            }
        }

        Files.writeString(csvPath, sb.toString(), StandardCharsets.UTF_8);
    }

    private static String dashPatternForSpeed(double speedMps) {
        if (Math.abs(speedMps - 0.5) < 1e-6) {
            return " stroke-dasharray=\"6,4\"";
        }
        if (Math.abs(speedMps - 1.5) < 1e-6) {
            return " stroke-dasharray=\"2,2\"";
        }
        return "";
    }

    private static String escapeXml(String s) {
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }
}