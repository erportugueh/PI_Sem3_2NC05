package pt.ipp.isep.dei.shoprobot.planning.fsiap.usfa02;

import pt.ipp.isep.dei.shoprobot.planning.fsiap.data.Uslp18Data;
import pt.ipp.isep.dei.shoprobot.planning.fsiap.usfa01.DeliveryTripPlanner;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

public class Usfa02Main {

    private record ScenarioSpec(String csvKey, String chartLabel, List<ThermalBalanceCalculator.WallSegmentThermal> segments,
                                int doorOpenings, double productMassKg) {}

    /** Massas de produtos refrigerados estudadas (kg) -> capacidade térmica C = rho V c_p + m c_prod. */
    private static final double[] PRODUCT_MASSES_KG = {0.0, 1.0, 5.0, 10.0, 25.0};
    private static final double TRIP_SPEED_MPS = 1.0;

    public static void main(String[] args) throws Exception {
        ThermalBalanceCalculator calc = new ThermalBalanceCalculator();
        Path outDir = Path.of("output", "usfa02");
        Files.createDirectories(outDir);

        // Dimensões interiores compatíveis com 80 L: 0.50 m x 0.40 m x 0.40 m = 0.080 m^3
        double lengthM = 0.50;
        double widthM = 0.40;
        double heightM = 0.40;
        double volumeM3 = calc.rectangularVolumeM3(lengthM, widthM, heightM);
        double areaM2 = calc.rectangularSurfaceAreaM2(lengthM, widthM, heightM);
        double exchangedAirPerOpeningM3 = 0.50 * volumeM3; // 50% de troca de ar por abertura

        double ambientTempC = ThermalBalanceCalculator.AMBIENT_TEMP_C;     // 22.0 °C
        double interiorTempC = ThermalBalanceCalculator.INTERIOR_TEMP_C;   // 4.0 °C
        double maxSafeTempC = ThermalBalanceCalculator.MAX_SAFE_TEMP_C;    // 8.0 °C
        double tripDurationS = 3600.0;                                     // 60 min (3600 s)
        double productMassKg = RefrigeratedCompartment.REFERENCE_PRODUCT_MASS_KG; // 10 kg de produtos refrigerados
        double productCoolingHeatJ = calc.productCoolingHeatJ(productMassKg,
                ThermalBalanceCalculator.PRODUCT_LOADING_TEMP_C, interiorTempC); // m c (T_carga - T_i)

        List<ScenarioSpec> scenarios = List.of(
                new ScenarioSpec(
                        "shade_only_0_openings",
                        "1. Paredes (sombra)",
                        List.of(new ThermalBalanceCalculator.WallSegmentThermal(tripDurationS, false)),
                        0, 0.0
                ),
                new ScenarioSpec(
                        "shade_3_door_openings",
                        "2. + 3 portas",
                        List.of(new ThermalBalanceCalculator.WallSegmentThermal(tripDurationS, false)),
                        3, 0.0
                ),
                new ScenarioSpec(
                        "50pct_skylight_3_openings",
                        "3. + 50% clarabóia",
                        List.of(
                                new ThermalBalanceCalculator.WallSegmentThermal(tripDurationS * 0.5, false),
                                new ThermalBalanceCalculator.WallSegmentThermal(tripDurationS * 0.5, true)
                        ),
                        3, 0.0
                ),
                new ScenarioSpec(
                        "50pct_skylight_3_openings_10kg_products",
                        "4. + 10 kg produtos",
                        List.of(
                                new ThermalBalanceCalculator.WallSegmentThermal(tripDurationS * 0.5, false),
                                new ThermalBalanceCalculator.WallSegmentThermal(tripDurationS * 0.5, true)
                        ),
                        3, productMassKg
                ),
                new ScenarioSpec(
                        "100pct_skylight_3_openings_10kg_products",
                        "5. 100% clarabóia",
                        List.of(new ThermalBalanceCalculator.WallSegmentThermal(tripDurationS, true)),
                        3, productMassKg
                )
        );

        // 1. Exportar CSV completo (NFR03)
        writeFullThermalCsv(
                outDir.resolve("usfa02-thermal-cooling-results.csv"),
                calc, areaM2, exchangedAirPerOpeningM3, ambientTempC, interiorTempC,
                maxSafeTempC, scenarios, productCoolingHeatJ, tripDurationS
        );

        // 2. Gráfico SVG 1: Evolução térmica T(t) após falha de refrigeração (com grelha, ticks SI e 4 curvas)
        writeDetailedFailureTemperatureSvg(
                outDir.resolve("usfa02-failure-temperature-curve.svg"),
                calc, areaM2, ambientTempC, interiorTempC, maxSafeTempC
        );

        // 3. Gráfico SVG 2: Potência elétrica P_cold (W) — Peltier vs. Compressor nos 4 cenários
        writeDetailedCoolingPowerSvg(
                outDir.resolve("usfa02-cooling-power-comparison.svg"),
                calc, areaM2, exchangedAirPerOpeningM3, ambientTempC, interiorTempC,
                scenarios, productCoolingHeatJ, tripDurationS
        );

        // 4. Decisão em caso de "Hardware failure" nas viagens reais refrigeradas (USLP18)
        writeRealTripFailureCsv(outDir.resolve("usfa02-failure-decisions-real-trips.csv"),
                Uslp18Data.load(Path.of("data", "uslp18")));

        // 5. Comparação com as leituras do componente Sensors (gth), se existir o registo
        Path gthLog = Path.of("data", "gth", "gth-readings.txt");
        if (Files.exists(gthLog)) {
            writeGthComparisonCsv(outDir.resolve("usfa02-gth-vs-model.csv"), gthLog);
        } else {
            System.out.println("Sem registo gth em " + gthLog + " - comparação com o modelo não executada.");
        }

        System.out.println("Artefactos USFA02 completos gerados em: " + outDir.toAbsolutePath());
    }

    /**
     * Para cada viagem de um robô refrigerado, pior caso: a falha ocorre à partida da estação e o tempo
     * restante é o tempo até chegar ao local de entrega. Compara com t_max para m_prod = 1, 10 e 25 kg.
     */
    static void writeRealTripFailureCsv(Path csvPath, Uslp18Data data) throws Exception {
        DeliveryTripPlanner planner = new DeliveryTripPlanner();
        RefrigeratedCompartment comp = new RefrigeratedCompartment();
        Uslp18Data.Stop elevator = data.elevatorLocation();
        double[] masses = {1.0, 10.0, 25.0};

        StringBuilder sb = new StringBuilder();
        sb.append("order_id,sub_order_id,robot_id,time_to_delivery_s,product_mass_kg,tau_s,time_to_tmax_s,action\n");
        for (Uslp18Data.SubOrder so : data.subOrders()) {
            Uslp18Data.Robot robot = data.robots().get(so.robotId());
            if (!robot.hasCooling()) {
                continue;
            }
            Uslp18Data.Station st = data.stations().get(robot.stationId());
            Uslp18Data.Stop station = new Uslp18Data.Stop(Uslp18Data.StopType.STATION, st.name(),
                    st.level(), st.longitude(), st.latitude());
            double toDelivery = timeToDeliveryS(planner.buildRoundTrip(station, so.stops(), elevator));
            for (double m : masses) {
                sb.append(String.format(Locale.US, "%s,%s,%s,%.1f,%.1f,%.1f,%.1f,%s\n",
                        so.orderId(), so.subOrderId(), robot.robotId(), toDelivery, m,
                        comp.timeConstantS(m), comp.timeToMaxTempS(m), comp.failureAction(m, toDelivery)));
            }
        }
        Files.writeString(csvPath, sb.toString(), StandardCharsets.UTF_8);
    }

    /** Tempo desde a partida até chegar ao local de entrega (deslocações + esperas anteriores). */
    static double timeToDeliveryS(DeliveryTripPlanner.TripProfile profile) {
        double t = 0.0;
        for (DeliveryTripPlanner.Segment seg : profile.segments()) {
            t += seg.distanceM() / TRIP_SPEED_MPS;
            if (seg.to().type() == Uslp18Data.StopType.DELIVERY) {
                return t;
            }
            t += seg.waitAtArrivalS();
        }
        return t;
    }

    /** Leituras gth (uma resposta JSON por linha, período de 10 s) vs. modelo com 10 kg de produtos. */
    private static void writeGthComparisonCsv(Path csvPath, Path gthLog) throws Exception {
        List<String> lines = Files.readAllLines(gthLog, StandardCharsets.UTF_8).stream()
                .filter(l -> l.contains("temp")).toList();
        GthSensorComparator comparator = new GthSensorComparator();
        RefrigeratedCompartment comp = new RefrigeratedCompartment();
        List<GthSensorComparator.Comparison> rows = comparator.compare(lines, 10.0, 5,
                ThermalBalanceCalculator.AMBIENT_TEMP_C, ThermalBalanceCalculator.INTERIOR_TEMP_C,
                comp.timeConstantS(RefrigeratedCompartment.REFERENCE_PRODUCT_MASS_KG));
        StringBuilder sb = new StringBuilder("time_s,measured_median_c,model_c,residual_c\n");
        for (GthSensorComparator.Comparison c : rows) {
            sb.append(String.format(Locale.US, "%.1f,%.2f,%.2f,%.2f\n",
                    c.timeS(), c.measuredC(), c.modelC(), c.residualC()));
        }
        Files.writeString(csvPath, sb.toString(), StandardCharsets.UTF_8);
        System.out.printf(Locale.US, "gth vs modelo: desvio máximo = %.2f °C%n", comparator.maxAbsResidualC(rows));
    }

    private static void writeFullThermalCsv(Path csvPath,
                                            ThermalBalanceCalculator calc,
                                            double areaM2,
                                            double exchangedAirPerOpeningM3,
                                            double ambientTempC,
                                            double interiorTempC,
                                            double maxSafeTempC,
                                            List<ScenarioSpec> scenarios,
                                            double productCoolingHeatJ,
                                            double tripDurationS) throws Exception {
        double rTot = calc.totalThermalResistanceKW(areaM2);
        double airVolumeM3 = new RefrigeratedCompartment().volumeM3();

        StringBuilder sb = new StringBuilder();
        sb.append("scenario,technology,cop,r_tot_k_per_w,avg_thermal_load_w,cooling_electrical_power_p_cold_w,")
          .append("product_mass_kg,thermal_capacity_j_per_k,time_constant_tau_s,time_to_tmax_8c_s,time_to_tmax_8c_min,action_for_1800s_remaining\n");

        for (ScenarioSpec scen : scenarios) {
            double totalHeatJ = calc.totalTripThermalEnergyJ(
                    areaM2, ambientTempC, interiorTempC, scen.segments(),
                    scen.doorOpenings(), exchangedAirPerOpeningM3,
                    calc.productCoolingHeatJ(scen.productMassKg(), ThermalBalanceCalculator.PRODUCT_LOADING_TEMP_C, interiorTempC)
            );
            double avgThermalPowerW = totalHeatJ / tripDurationS;

            for (CoolingTechnology tech : CoolingTechnology.values()) {
                double pColdW = calc.coolingElectricalPowerW(totalHeatJ, tripDurationS, tech);
                for (double mProd : PRODUCT_MASSES_KG) {
                    double cTh = calc.thermalCapacityJK(airVolumeM3, mProd);
                    double tauS = calc.thermalTimeConstantS(areaM2, cTh);
                    double tMaxS = calc.timeToReachMaxTempS(ambientTempC, interiorTempC, maxSafeTempC, tauS);
                    String action = calc.failureAction(ambientTempC, interiorTempC, maxSafeTempC, tauS, 1800.0);

                    sb.append(String.format(Locale.US,
                            "%s,%s,%.1f,%.6f,%.4f,%.4f,%.1f,%.2f,%.2f,%.2f,%.2f,%s\n",
                            scen.csvKey(), tech.getLabel(), tech.getCop(), rTot,
                            avgThermalPowerW, pColdW, mProd, cTh, tauS, tMaxS, tMaxS / 60.0, action));
                }
            }
        }

        Files.writeString(csvPath, sb.toString(), StandardCharsets.UTF_8);
    }

    private static void writeDetailedFailureTemperatureSvg(Path svgPath,
                                                         ThermalBalanceCalculator calc,
                                                         double areaM2,
                                                         double ambientTempC,
                                                         double initialTempC,
                                                         double maxSafeTempC) throws Exception {
        int width = 980;
        int height = 540;
        int ml = 85;
        int mr = 255;
        int mt = 60;
        int mb = 75;
        int pw = width - ml - mr;
        int ph = height - mt - mb;

        double maxTimeS = 14400.0;
        double minTempC = 0.0;
        double maxTempC = 24.0;

        double airVolumeM3 = new RefrigeratedCompartment().volumeM3();
        double[] capacities = new double[PRODUCT_MASSES_KG.length];
        String[] labels = new String[PRODUCT_MASSES_KG.length];
        for (int i = 0; i < capacities.length; i++) {
            capacities[i] = calc.thermalCapacityJK(airVolumeM3, PRODUCT_MASSES_KG[i]);
            labels[i] = String.format(Locale.US, "m_prod = %.0f kg (C = %.0f J/K)", PRODUCT_MASSES_KG[i], capacities[i]);
        }
        String[] colors = {"#d62728", "#9467bd", "#1f77b4", "#ff7f0e", "#2ca02c"};

        StringBuilder svg = new StringBuilder();
        svg.append(String.format(Locale.US,
                "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"%d\" height=\"%d\" viewBox=\"0 0 %d %d\">\n",
                width, height, width, height));
        svg.append("<rect width=\"100%\" height=\"100%\" fill=\"#ffffff\"/>\n");
        svg.append(String.format(Locale.US,
                "<text x=\"%.1f\" y=\"32\" font-family=\"Arial, sans-serif\" font-size=\"15\" font-weight=\"bold\" " +
                "text-anchor=\"middle\" fill=\"#111111\">USFA02: Evolução Térmica após Falha de Refrigeração (T_a = 22 °C, T_0 = 4 °C)</text>\n",
                ml + pw / 2.0));

        // Grelha horizontal e ticks Y (°C)
        for (int yVal = 0; yVal <= 24; yVal += 4) {
            double yPx = mt + ph - ((yVal - minTempC) / (maxTempC - minTempC)) * ph;
            svg.append(String.format(Locale.US,
                    "<line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#e2e2e2\" stroke-width=\"1\"/>\n",
                    ml, yPx, ml + pw, yPx));
            svg.append(String.format(Locale.US,
                    "<text x=\"%d\" y=\"%.1f\" font-family=\"Arial, sans-serif\" font-size=\"12\" text-anchor=\"end\" fill=\"#333333\">%d</text>\n",
                    ml - 10, yPx + 4.0, yVal));
        }

        // Grelha vertical e ticks X (s)
        for (int tS = 0; tS <= 14400; tS += 1800) {
            double xPx = ml + (tS / maxTimeS) * pw;
            svg.append(String.format(Locale.US,
                    "<line x1=\"%.1f\" y1=\"%d\" x2=\"%.1f\" y2=\"%d\" stroke=\"#f2f2f2\" stroke-width=\"1\"/>\n",
                    xPx, mt, xPx, mt + ph));
            svg.append(String.format(Locale.US,
                    "<text x=\"%.1f\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"12\" text-anchor=\"middle\" fill=\"#333333\">%d</text>\n",
                    xPx, mt + ph + 22, tS));
        }

        // Linha limite T_max = 8 °C
        double yTmax = mt + ph - ((maxSafeTempC - minTempC) / (maxTempC - minTempC)) * ph;
        svg.append(String.format(Locale.US,
                "<line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#000000\" stroke-width=\"1.8\" stroke-dasharray=\"8,5\"/>\n",
                ml, yTmax, ml + pw, yTmax));

        // Eixos
        svg.append(String.format(Locale.US,
                "<line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#000000\" stroke-width=\"1.5\"/>\n",
                ml, mt + ph, ml + pw, mt + ph));
        svg.append(String.format(Locale.US,
                "<line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#000000\" stroke-width=\"1.5\"/>\n",
                ml, mt, ml, mt + ph));

        svg.append(String.format(Locale.US,
                "<text x=\"%.1f\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"13\" font-weight=\"bold\" text-anchor=\"middle\" fill=\"#111111\">" +
                "Tempo após falha, t (s)</text>\n",
                ml + pw / 2.0, height - 20));
        svg.append(String.format(Locale.US,
                "<text x=\"24\" y=\"%.1f\" font-family=\"Arial, sans-serif\" font-size=\"13\" font-weight=\"bold\" text-anchor=\"middle\" fill=\"#111111\" " +
                "transform=\"rotate(-90 24 %.1f)\">Temperatura interior, T (°C)</text>\n",
                mt + ph / 2.0, mt + ph / 2.0));

        // Legenda à direita
        int legX = ml + pw + 18;
        int legY = mt + 10;
        svg.append(String.format(Locale.US,
                "<text x=\"%d\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"13\" font-weight=\"bold\" fill=\"#111111\">Produtos no compartimento</text>\n",
                legX, legY));

        for (int i = 0; i < capacities.length; i++) {
            double tau = calc.thermalTimeConstantS(areaM2, capacities[i]);
            StringBuilder pts = new StringBuilder();
            for (int s = 0; s <= 14400; s += 30) {
                double temp = calc.temperatureAfterFailureC(ambientTempC, initialTempC, s, tau);
                double x = ml + (s / maxTimeS) * pw;
                double y = mt + ph - ((temp - minTempC) / (maxTempC - minTempC)) * ph;
                pts.append(String.format(Locale.US, "%.1f,%.1f ", x, y));
            }
            svg.append(String.format(Locale.US,
                    "<polyline fill=\"none\" stroke=\"%s\" stroke-width=\"2.3\" points=\"%s\"/>\n",
                    colors[i], pts.toString().trim()));

            int itemY = legY + 26 + i * 26;
            svg.append(String.format(Locale.US,
                    "<line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"%s\" stroke-width=\"2.5\"/>\n",
                    legX, itemY - 4, legX + 24, itemY - 4, colors[i]));
            svg.append(String.format(Locale.US,
                    "<text x=\"%d\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"11\" fill=\"#222222\">%s</text>\n",
                    legX + 30, itemY, labels[i]));
        }

        int limY = legY + 26 + capacities.length * 26;
        svg.append(String.format(Locale.US,
                "<line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#000000\" stroke-width=\"1.8\" stroke-dasharray=\"8,5\"/>\n",
                legX, limY - 4, legX + 24, limY - 4));
        svg.append(String.format(Locale.US,
                "<text x=\"%d\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"11\" fill=\"#222222\">Limite T_max = 8 °C</text>\n",
                legX + 30, limY));

        svg.append("</svg>\n");
        Files.writeString(svgPath, svg.toString(), StandardCharsets.UTF_8);
    }

    private static void writeDetailedCoolingPowerSvg(Path svgPath,
                                                     ThermalBalanceCalculator calc,
                                                     double areaM2,
                                                     double exchangedAirPerOpeningM3,
                                                     double ambientTempC,
                                                     double interiorTempC,
                                                     List<ScenarioSpec> scenarios,
                                                     double productCoolingHeatJ,
                                                     double tripDurationS) throws Exception {
        int width = 980;
        int height = 520;
        int ml = 85;
        int mr = 230;
        int mt = 60;
        int mb = 85;
        int pw = width - ml - mr;
        int ph = height - mt - mb;

        double maxPowerW = 140.0;

        StringBuilder svg = new StringBuilder();
        svg.append(String.format(Locale.US,
                "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"%d\" height=\"%d\" viewBox=\"0 0 %d %d\">\n",
                width, height, width, height));
        svg.append("<rect width=\"100%\" height=\"100%\" fill=\"#ffffff\"/>\n");
        svg.append(String.format(Locale.US,
                "<text x=\"%.1f\" y=\"32\" font-family=\"Arial, sans-serif\" font-size=\"15\" font-weight=\"bold\" " +
                "text-anchor=\"middle\" fill=\"#111111\">USFA02: Potência Elétrica de Refrigeração — Peltier vs. Compressor</text>\n",
                ml + pw / 2.0));

        // Grelha horizontal e ticks Y (W)
        for (int yVal = 0; yVal <= 140; yVal += 20) {
            double yPx = mt + ph - (yVal / maxPowerW) * ph;
            svg.append(String.format(Locale.US,
                    "<line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#e2e2e2\" stroke-width=\"1\"/>\n",
                    ml, yPx, ml + pw, yPx));
            svg.append(String.format(Locale.US,
                    "<text x=\"%d\" y=\"%.1f\" font-family=\"Arial, sans-serif\" font-size=\"12\" text-anchor=\"end\" fill=\"#333333\">%d</text>\n",
                    ml - 10, yPx + 4.0, yVal));
        }

        // Eixos
        svg.append(String.format(Locale.US,
                "<line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#000000\" stroke-width=\"1.5\"/>\n",
                ml, mt + ph, ml + pw, mt + ph));
        svg.append(String.format(Locale.US,
                "<line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#000000\" stroke-width=\"1.5\"/>\n",
                ml, mt, ml, mt + ph));

        svg.append(String.format(Locale.US,
                "<text x=\"%.1f\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"13\" font-weight=\"bold\" text-anchor=\"middle\" fill=\"#111111\">" +
                "Cenário cumulativo da entrega (duração = 3600 s; produtos carregados a 8 °C)</text>\n",
                ml + pw / 2.0, height - 20));
        svg.append(String.format(Locale.US,
                "<text x=\"24\" y=\"%.1f\" font-family=\"Arial, sans-serif\" font-size=\"13\" font-weight=\"bold\" text-anchor=\"middle\" fill=\"#111111\" " +
                "transform=\"rotate(-90 24 %.1f)\">Potência elétrica, P_cold (W)</text>\n",
                mt + ph / 2.0, mt + ph / 2.0));

        double groupW = (double) pw / scenarios.size();
        double barW = 42.0;

        for (int i = 0; i < scenarios.size(); i++) {
            ScenarioSpec scen = scenarios.get(i);
            double totalHeatJ = calc.totalTripThermalEnergyJ(
                    areaM2, ambientTempC, interiorTempC, scen.segments(),
                    scen.doorOpenings(), exchangedAirPerOpeningM3,
                    calc.productCoolingHeatJ(scen.productMassKg(), ThermalBalanceCalculator.PRODUCT_LOADING_TEMP_C, interiorTempC)
            );
            double pPeltier = calc.coolingElectricalPowerW(totalHeatJ, tripDurationS, CoolingTechnology.PELTIER);
            double pComp = calc.coolingElectricalPowerW(totalHeatJ, tripDurationS, CoolingTechnology.COMPRESSOR);

            double centerX = ml + (i + 0.5) * groupW;
            double hPel = (pPeltier / maxPowerW) * ph;
            double hCmp = (pComp / maxPowerW) * ph;

            double xPel = centerX - barW - 4.0;
            double xCmp = centerX + 4.0;

            svg.append(String.format(Locale.US,
                    "<rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#d95f02\"/>\n",
                    xPel, mt + ph - hPel, barW, hPel));
            svg.append(String.format(Locale.US,
                    "<text x=\"%.1f\" y=\"%.1f\" font-family=\"Arial, sans-serif\" font-size=\"11\" text-anchor=\"middle\" fill=\"#111111\">%.1f W</text>\n",
                    xPel + barW / 2.0, mt + ph - hPel - 6.0, pPeltier));

            svg.append(String.format(Locale.US,
                    "<rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#1b9e77\"/>\n",
                    xCmp, mt + ph - hCmp, barW, hCmp));
            svg.append(String.format(Locale.US,
                    "<text x=\"%.1f\" y=\"%.1f\" font-family=\"Arial, sans-serif\" font-size=\"11\" text-anchor=\"middle\" fill=\"#111111\">%.1f W</text>\n",
                    xCmp + barW / 2.0, mt + ph - hCmp - 6.0, pComp));

            svg.append(String.format(Locale.US,
                    "<text x=\"%.1f\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"11\" text-anchor=\"middle\" fill=\"#222222\">%s</text>\n",
                    centerX, mt + ph + 22, scen.chartLabel()));
        }

        // Legenda à direita
        int legX = ml + pw + 18;
        int legY = mt + 15;
        svg.append(String.format(Locale.US,
                "<text x=\"%d\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"13\" font-weight=\"bold\" fill=\"#111111\">Tecnologia</text>\n",
                legX, legY));
        svg.append(String.format(Locale.US,
                "<rect x=\"%d\" y=\"%d\" width=\"16\" height=\"16\" fill=\"#d95f02\"/>\n",
                legX, legY + 14));
        svg.append(String.format(Locale.US,
                "<text x=\"%d\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"12\" fill=\"#222222\">Peltier (COP = 0.5)</text>\n",
                legX + 24, legY + 27));
        svg.append(String.format(Locale.US,
                "<rect x=\"%d\" y=\"%d\" width=\"16\" height=\"16\" fill=\"#1b9e77\"/>\n",
                legX, legY + 42));
        svg.append(String.format(Locale.US,
                "<text x=\"%d\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"12\" fill=\"#222222\">Compressor (COP = 2.0)</text>\n",
                legX + 24, legY + 55));

        svg.append("</svg>\n");
        Files.writeString(svgPath, svg.toString(), StandardCharsets.UTF_8);
    }
}