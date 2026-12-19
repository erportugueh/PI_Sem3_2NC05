package pt.ipp.isep.dei.shoprobot.planning.fsiap.usfa02;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Compara as leituras do componente Sensors (comando gth, resposta {"hum":xx, "temp":xx})
 * com o modelo térmico T(t) = T_a - (T_a - T_0) e^(-t/tau) após uma falha de refrigeração.
 * As leituras são filtradas com a mediana móvel de n amostras, como no componente Sensors (Secção 5.2.5).
 */
public class GthSensorComparator {

    private static final Pattern TEMP = Pattern.compile("\"temp\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)");

    public record Comparison(double timeS, double measuredC, double modelC, double residualC) {}

    /** Extrai a temperatura (°C) de uma resposta gth. */
    public double parseTemperatureC(String gthJson) {
        Matcher m = TEMP.matcher(gthJson);
        if (!m.find()) {
            throw new IllegalArgumentException("Invalid gth response: " + gthJson);
        }
        return Double.parseDouble(m.group(1));
    }

    /** Mediana móvel causal: o valor i é a mediana das últimas min(n, i+1) leituras. */
    public double[] movingMedian(double[] values, int n) {
        if (n <= 0) {
            throw new IllegalArgumentException("n must be positive.");
        }
        double[] out = new double[values.length];
        for (int i = 0; i < values.length; i++) {
            int from = Math.max(0, i - n + 1);
            double[] window = Arrays.copyOfRange(values, from, i + 1);
            Arrays.sort(window);
            int len = window.length;
            out[i] = (len % 2 == 1) ? window[len / 2] : 0.5 * (window[len / 2 - 1] + window[len / 2]);
        }
        return out;
    }

    /** Compara as leituras (amostradas de samplePeriodS em samplePeriodS desde a falha) com o modelo. */
    public List<Comparison> compare(List<String> gthResponses, double samplePeriodS, int medianWindow,
                                    double ambientC, double initialC, double tauS) {
        double[] raw = new double[gthResponses.size()];
        for (int i = 0; i < raw.length; i++) {
            raw[i] = parseTemperatureC(gthResponses.get(i));
        }
        double[] filtered = movingMedian(raw, medianWindow);
        ThermalBalanceCalculator calc = new ThermalBalanceCalculator();
        List<Comparison> result = new ArrayList<>();
        for (int i = 0; i < filtered.length; i++) {
            double t = i * samplePeriodS;
            double model = calc.temperatureAfterFailureC(ambientC, initialC, t, tauS);
            result.add(new Comparison(t, filtered[i], model, filtered[i] - model));
        }
        return result;
    }

    /** Maior desvio absoluto entre leituras filtradas e modelo. */
    public double maxAbsResidualC(List<Comparison> comparisons) {
        double max = 0.0;
        for (Comparison c : comparisons) {
            max = Math.max(max, Math.abs(c.residualC()));
        }
        return max;
    }
}
