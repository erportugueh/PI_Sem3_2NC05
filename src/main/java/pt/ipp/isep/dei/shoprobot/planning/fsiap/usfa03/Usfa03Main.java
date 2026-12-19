package pt.ipp.isep.dei.shoprobot.planning.fsiap.usfa03;

import pt.ipp.isep.dei.shoprobot.planning.fsiap.data.Uslp18Data;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

public class Usfa03Main {

    private static final double[] SPEEDS_MPS = {0.5, 1.0, 1.5};
    private static final double[] LOADS_KG = {0.0, 5.0, 10.0, 15.0, 20.0, 25.0, 30.0};

    /**
     * Alcance efetivo de deteção usado no dimensionamento (m): valor conservador, muito abaixo do alcance
     * nominal de um LiDAR 2D de 905 nm, para cobrir alvos de baixa refletividade (roupa escura),
     * vidro (R ~ 8 %) e oclusões por pessoas num corredor movimentado.
     */
    static final double DETECTION_RANGE_M = 3.0;
    /**
     * Margem de segurança (m): folga mínima de ~0.5 m até à pessoa/obstáculo mais ~0.5 m que um peão a
     * ~1.4 m/s percorre na sua direção durante t_r = 0.3 s (~0.4 m), arredondado.
     */
    static final double SAFETY_MARGIN_M = 1.0;
    /** Velocidade máxima de cruzeiro estudada (m/s); limita a velocidade de operação. */
    static final double MAX_CRUISE_SPEED_MPS = 1.5;

    public static void main(String[] args) throws Exception {
        BrakingAndDetectionCalculator calc = new BrakingAndDetectionCalculator();
        Path outDir = Path.of("output", "usfa03");
        Files.createDirectories(outDir);

        double boxFrictionCoeff = 0.40;  // coeficiente estático produto-caixa justificado
        double detectionRangeM = DETECTION_RANGE_M;
        double safetyMarginM = SAFETY_MARGIN_M;

        // 1. Exportar CSV completo (NFR03)
        writeFullBrakingCsv(
                outDir.resolve("usfa03-braking-and-safe-speed.csv"),
                calc, boxFrictionCoeff, detectionRangeM, safetyMarginM
        );

        // 2. Gráfico SVG 1: Distância de paragem vs. carga (Robô Standard — 6 curvas: 2 pisos x 3 velocidades)
        writeDetailedStoppingDistanceSvg(
                outDir.resolve("usfa03-stopping-distance-standard.svg"),
                calc,
                BrakingAndDetectionCalculator.STANDARD_ROBOT_MASS_KG,
                "USFA03: Distância de Paragem vs. Carga — Robô Standard (m_r = 35 kg, F_b = 60 N)"
        );

        // 3. Gráfico SVG 2: Distância de paragem vs. carga (Robô Refrigerado — 6 curvas: 2 pisos x 3 velocidades)
        writeDetailedStoppingDistanceSvg(
                outDir.resolve("usfa03-stopping-distance-refrigerated.svg"),
                calc,
                BrakingAndDetectionCalculator.REFRIGERATED_ROBOT_MASS_KG,
                "USFA03: Distância de Paragem vs. Carga — Robô Refrigerado (m_r = 45 kg, F_b = 60 N)"
        );

        // 4. Gráfico SVG 3: Limites físicos de desaceleração (motores vs. aderência vs. deslizamento da carga)
        writeDetailedDecelerationLimitsSvg(
                outDir.resolve("usfa03-deceleration-limits.svg"),
                boxFrictionCoeff
        );

        // 5. Velocidade máxima segura de cada robô da frota (export-robots.csv), com e sem carga
        writeFleetSafeSpeedCsv(outDir.resolve("usfa03-fleet-max-safe-speed.csv"), calc,
                Uslp18Data.load(Path.of("data", "uslp18")));

        System.out.println("Artefactos USFA03 completos gerados em: " + outDir.toAbsolutePath());
    }

    static void writeFleetSafeSpeedCsv(Path csvPath, BrakingAndDetectionCalculator calc,
                                       Uslp18Data data) throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("robot_id,refrigerated,robot_mass_kg,load_kg,surface,deceleration_m_s2,limited_by,")
          .append("max_safe_speed_m_s,operating_speed_limit_m_s\n");
        for (Uslp18Data.Robot r : data.robots().values()) {
            double mR = r.hasCooling()
                    ? BrakingAndDetectionCalculator.REFRIGERATED_ROBOT_MASS_KG
                    : BrakingAndDetectionCalculator.STANDARD_ROBOT_MASS_KG;
            double maxLoad = Math.min(r.maxWeightKg(), BrakingAndDetectionCalculator.MAX_LOAD_KG);
            for (double load : new double[]{0.0, maxLoad}) {
                for (SurfaceCondition surface : SurfaceCondition.values()) {
                    BrakingAndDetectionCalculator.BrakingMetrics m = calc.computeBrakingMetrics(mR, load, 1.0, surface);
                    double vSafe = calc.maxSafeSpeedMps(mR, load, surface, DETECTION_RANGE_M, SAFETY_MARGIN_M);
                    sb.append(String.format(Locale.US, "%s,%b,%.1f,%.1f,%s,%.4f,%s,%.4f,%.2f\n",
                            r.robotId(), r.hasCooling(), mR, load, surface.getLabel(), m.effectiveDecelMps2(),
                            m.limitedByMotor() ? "motor" : "grip", vSafe, Math.min(vSafe, MAX_CRUISE_SPEED_MPS)));
                }
            }
        }
        Files.writeString(csvPath, sb.toString(), StandardCharsets.UTF_8);
    }

    private static void writeFullBrakingCsv(Path csvPath,
                                             BrakingAndDetectionCalculator calc,
                                             double boxFrictionCoeff,
                                             double detectionRangeM,
                                             double safetyMarginM) throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("robot_type,robot_mass_kg,load_mass_kg,surface,mu_s,speed_m_s,deceleration_m_s2,")
          .append("limited_by_motor,reaction_distance_m,braking_distance_m,stopping_distance_m,")
          .append("stopping_time_s,load_slides,max_safe_speed_m_s\n");

        Object[][] robots = {
                {"standard", BrakingAndDetectionCalculator.STANDARD_ROBOT_MASS_KG},
                {"refrigerated", BrakingAndDetectionCalculator.REFRIGERATED_ROBOT_MASS_KG}
        };

        for (Object[] robot : robots) {
            String robotType = (String) robot[0];
            double mR = (double) robot[1];

            for (SurfaceCondition surface : SurfaceCondition.values()) {
                for (double mC : LOADS_KG) {
                    for (double v : SPEEDS_MPS) {
                        BrakingAndDetectionCalculator.BrakingMetrics m =
                                calc.computeBrakingMetrics(mR, mC, v, surface);
                        boolean slides = calc.willLoadSlide(m.effectiveDecelMps2(), boxFrictionCoeff);
                        double vSafe = calc.maxSafeSpeedMps(mR, mC, surface, detectionRangeM, safetyMarginM);

                        sb.append(String.format(Locale.US,
                                "%s,%.1f,%.1f,%s,%.1f,%.1f,%.4f,%b,%.4f,%.4f,%.4f,%.4f,%b,%.4f\n",
                                robotType, mR, mC, surface.getLabel(), surface.getStaticFrictionCoeff(),
                                v, m.effectiveDecelMps2(), m.limitedByMotor(), m.reactionDistanceM(),
                                m.brakingDistanceM(), m.stoppingDistanceM(), m.stoppingTimeS(),
                                slides, vSafe));
                    }
                }
            }
        }

        Files.writeString(csvPath, sb.toString(), StandardCharsets.UTF_8);
    }

    private static void writeDetailedStoppingDistanceSvg(Path svgPath,
                                                         BrakingAndDetectionCalculator calc,
                                                         double robotMassKg,
                                                         String title) throws Exception {
        int width = 980;
        int height = 540;
        int ml = 85;
        int mr = 255;
        int mt = 60;
        int mb = 75;
        int pw = width - ml - mr;
        int ph = height - mt - mb;

        double maxLoadKg = 30.0;
        double maxDistM = 2.4;
        int yTicks = 6;

        SurfaceCondition[] surfaces = SurfaceCondition.values();
        String[] surfaceColors = {"#1f77b4", "#ff7f0e"};

        StringBuilder svg = new StringBuilder();
        svg.append(String.format(Locale.US,
                "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"%d\" height=\"%d\" viewBox=\"0 0 %d %d\">\n",
                width, height, width, height));
        svg.append("<rect width=\"100%\" height=\"100%\" fill=\"#ffffff\"/>\n");
        svg.append(String.format(Locale.US,
                "<text x=\"%.1f\" y=\"32\" font-family=\"Arial, sans-serif\" font-size=\"15\" font-weight=\"bold\" " +
                "text-anchor=\"middle\" fill=\"#111111\">%s</text>\n",
                ml + pw / 2.0, escapeXml(title)));

        // Grelha horizontal e valores numéricos no eixo Y (m)
        for (int i = 0; i <= yTicks; i++) {
            double yVal = (maxDistM / yTicks) * i;
            double yPx = mt + ph - (yVal / maxDistM) * ph;
            svg.append(String.format(Locale.US,
                    "<line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#e2e2e2\" stroke-width=\"1\"/>\n",
                    ml, yPx, ml + pw, yPx));
            svg.append(String.format(Locale.US,
                    "<text x=\"%d\" y=\"%.1f\" font-family=\"Arial, sans-serif\" font-size=\"12\" " +
                    "text-anchor=\"end\" fill=\"#333333\">%.1f</text>\n",
                    ml - 10, yPx + 4.0, yVal));
        }

        // Grelha vertical e valores numéricos no eixo X (kg)
        for (double mc : LOADS_KG) {
            double xPx = ml + (mc / maxLoadKg) * pw;
            svg.append(String.format(Locale.US,
                    "<line x1=\"%.1f\" y1=\"%d\" x2=\"%.1f\" y2=\"%d\" stroke=\"#f2f2f2\" stroke-width=\"1\"/>\n",
                    xPx, mt, xPx, mt + ph));
            svg.append(String.format(Locale.US,
                    "<text x=\"%.1f\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"12\" " +
                    "text-anchor=\"middle\" fill=\"#333333\">%.0f</text>\n",
                    xPx, mt + ph + 22, mc));
        }

        // Eixos
        svg.append(String.format(Locale.US,
                "<line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#000000\" stroke-width=\"1.5\"/>\n",
                ml, mt + ph, ml + pw, mt + ph));
        svg.append(String.format(Locale.US,
                "<line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#000000\" stroke-width=\"1.5\"/>\n",
                ml, mt, ml, mt + ph));

        // Rótulos dos eixos em unidades SI
        svg.append(String.format(Locale.US,
                "<text x=\"%.1f\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"13\" font-weight=\"bold\" " +
                "text-anchor=\"middle\" fill=\"#111111\">Massa da carga, m_c (kg)</text>\n",
                ml + pw / 2.0, height - 20));
        svg.append(String.format(Locale.US,
                "<text x=\"24\" y=\"%.1f\" font-family=\"Arial, sans-serif\" font-size=\"13\" font-weight=\"bold\" " +
                "text-anchor=\"middle\" fill=\"#111111\" transform=\"rotate(-90 24 %.1f)\">" +
                "Distância de paragem, d_stop (m)</text>\n",
                mt + ph / 2.0, mt + ph / 2.0));

        // Legenda à direita
        int legX = ml + pw + 18;
        int legY = mt + 10;
        svg.append(String.format(Locale.US,
                "<text x=\"%d\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"13\" font-weight=\"bold\" " +
                "fill=\"#111111\">Condições (Piso, Velocidade)</text>\n",
                legX, legY));

        int idx = 0;
        for (int s = 0; s < surfaces.length; s++) {
            for (double v : SPEEDS_MPS) {
                StringBuilder pts = new StringBuilder();
                for (double mc : LOADS_KG) {
                    BrakingAndDetectionCalculator.BrakingMetrics m =
                            calc.computeBrakingMetrics(robotMassKg, mc, v, surfaces[s]);
                    double xPx = ml + (mc / maxLoadKg) * pw;
                    double yPx = mt + ph - (Math.min(m.stoppingDistanceM(), maxDistM) / maxDistM) * ph;
                    pts.append(String.format(Locale.US, "%.1f,%.1f ", xPx, yPx));
                }

                String dashAttr = dashPatternForSpeed(v);
                svg.append(String.format(Locale.US,
                        "<polyline fill=\"none\" stroke=\"%s\" stroke-width=\"2.2\"%s points=\"%s\"/>\n",
                        surfaceColors[s], dashAttr, pts.toString().trim()));

                int itemY = legY + 26 + idx * 25;
                svg.append(String.format(Locale.US,
                        "<line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"%s\" stroke-width=\"2.5\"%s/>\n",
                        legX, itemY - 4, legX + 24, itemY - 4, surfaceColors[s], dashAttr));
                svg.append(String.format(Locale.US,
                        "<text x=\"%d\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"11\" fill=\"#222222\">" +
                        "%s (μ_s=%.1f), v=%.1f m/s</text>\n",
                        legX + 30, itemY, surfaces[s].getLabel(), surfaces[s].getStaticFrictionCoeff(), v));
                idx++;
            }
        }

        svg.append("</svg>\n");
        Files.writeString(svgPath, svg.toString(), StandardCharsets.UTF_8);
    }

    private static void writeDetailedDecelerationLimitsSvg(Path svgPath, double boxFrictionCoeff) throws Exception {
        int width = 980;
        int height = 520;
        int ml = 85;
        int mr = 255;
        int mt = 60;
        int mb = 75;
        int pw = width - ml - mr;
        int ph = height - mt - mb;

        double maxLoadKg = 30.0;
        double maxDecel = 6.5;
        int yTicks = 6;

        StringBuilder svg = new StringBuilder();
        svg.append(String.format(Locale.US,
                "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"%d\" height=\"%d\" viewBox=\"0 0 %d %d\">\n",
                width, height, width, height));
        svg.append("<rect width=\"100%\" height=\"100%\" fill=\"#ffffff\"/>\n");
        svg.append(String.format(Locale.US,
                "<text x=\"%.1f\" y=\"32\" font-family=\"Arial, sans-serif\" font-size=\"15\" font-weight=\"bold\" " +
                "text-anchor=\"middle\" fill=\"#111111\">USFA03: Desaceleração — Limite dos Motores vs. Limite de Aderência</text>\n",
                ml + pw / 2.0));

        // Grelha horizontal e valores numéricos no eixo Y (m/s^2)
        for (int i = 0; i <= yTicks; i++) {
            double yVal = (6.0 / yTicks) * i;
            double yPx = mt + ph - (yVal / maxDecel) * ph;
            svg.append(String.format(Locale.US,
                    "<line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#e2e2e2\" stroke-width=\"1\"/>\n",
                    ml, yPx, ml + pw, yPx));
            svg.append(String.format(Locale.US,
                    "<text x=\"%d\" y=\"%.1f\" font-family=\"Arial, sans-serif\" font-size=\"12\" " +
                    "text-anchor=\"end\" fill=\"#333333\">%.1f</text>\n",
                    ml - 10, yPx + 4.0, yVal));
        }

        // Grelha vertical e valores numéricos no eixo X (kg)
        for (double mc : LOADS_KG) {
            double xPx = ml + (mc / maxLoadKg) * pw;
            svg.append(String.format(Locale.US,
                    "<line x1=\"%.1f\" y1=\"%d\" x2=\"%.1f\" y2=\"%d\" stroke=\"#f2f2f2\" stroke-width=\"1\"/>\n",
                    xPx, mt, xPx, mt + ph));
            svg.append(String.format(Locale.US,
                    "<text x=\"%.1f\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"12\" " +
                    "text-anchor=\"middle\" fill=\"#333333\">%.0f</text>\n",
                    xPx, mt + ph + 22, mc));
        }

        // Eixos
        svg.append(String.format(Locale.US,
                "<line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#000000\" stroke-width=\"1.5\"/>\n",
                ml, mt + ph, ml + pw, mt + ph));
        svg.append(String.format(Locale.US,
                "<line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#000000\" stroke-width=\"1.5\"/>\n",
                ml, mt, ml, mt + ph));

        svg.append(String.format(Locale.US,
                "<text x=\"%.1f\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"13\" font-weight=\"bold\" " +
                "text-anchor=\"middle\" fill=\"#111111\">Massa da carga, m_c (kg)</text>\n",
                ml + pw / 2.0, height - 20));
        svg.append(String.format(Locale.US,
                "<text x=\"24\" y=\"%.1f\" font-family=\"Arial, sans-serif\" font-size=\"13\" font-weight=\"bold\" " +
                "text-anchor=\"middle\" fill=\"#111111\" transform=\"rotate(-90 24 %.1f)\">" +
                "Desaceleração, a (m/s²)</text>\n",
                mt + ph / 2.0, mt + ph / 2.0));

        double g = BrakingAndDetectionCalculator.GRAVITY_M_S2;
        double fb = BrakingAndDetectionCalculator.MAX_MOTOR_BRAKING_FORCE_N;

        double[][] curveValues = new double[5][LOADS_KG.length];
        for (int i = 0; i < LOADS_KG.length; i++) {
            double mc = LOADS_KG[i];
            curveValues[0][i] = 0.6 * g;
            curveValues[1][i] = 0.3 * g;
            curveValues[2][i] = boxFrictionCoeff * g;
            curveValues[3][i] = fb / (BrakingAndDetectionCalculator.STANDARD_ROBOT_MASS_KG + mc);
            curveValues[4][i] = fb / (BrakingAndDetectionCalculator.REFRIGERATED_ROBOT_MASS_KG + mc);
        }

        String[] labels = {
                "Aderência piso seco (μ_s = 0.6)",
                "Aderência piso molhado (μ_s = 0.3)",
                String.format(Locale.US, "Deslizamento carga (μ_box = %.1f)", boxFrictionCoeff),
                "Motor Robô Standard (m_r = 35 kg)",
                "Motor Robô Refrigerado (m_r = 45 kg)"
        };
        String[] colors = {"#2ca02c", "#ff7f0e", "#9467bd", "#1f77b4", "#d62728"};
        String[] dashes = {" stroke-dasharray=\"8,4\"", " stroke-dasharray=\"8,4\"", " stroke-dasharray=\"3,3\"", "", ""};

        int legX = ml + pw + 18;
        int legY = mt + 10;
        svg.append(String.format(Locale.US,
                "<text x=\"%d\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"13\" font-weight=\"bold\" " +
                "fill=\"#111111\">Limites Físicos</text>\n",
                legX, legY));

        for (int c = 0; c < labels.length; c++) {
            StringBuilder pts = new StringBuilder();
            for (int i = 0; i < LOADS_KG.length; i++) {
                double xPx = ml + (LOADS_KG[i] / maxLoadKg) * pw;
                double yPx = mt + ph - (curveValues[c][i] / maxDecel) * ph;
                pts.append(String.format(Locale.US, "%.1f,%.1f ", xPx, yPx));
            }
            svg.append(String.format(Locale.US,
                    "<polyline fill=\"none\" stroke=\"%s\" stroke-width=\"2.3\"%s points=\"%s\"/>\n",
                    colors[c], dashes[c], pts.toString().trim()));

            int itemY = legY + 26 + c * 26;
            svg.append(String.format(Locale.US,
                    "<line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"%s\" stroke-width=\"2.5\"%s/>\n",
                    legX, itemY - 4, legX + 24, itemY - 4, colors[c], dashes[c]));
            svg.append(String.format(Locale.US,
                    "<text x=\"%d\" y=\"%d\" font-family=\"Arial, sans-serif\" font-size=\"11\" fill=\"#222222\">%s</text>\n",
                    legX + 30, itemY, labels[c]));
        }

        svg.append("</svg>\n");
        Files.writeString(svgPath, svg.toString(), StandardCharsets.UTF_8);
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