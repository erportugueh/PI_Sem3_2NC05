package pt.ipp.isep.dei.shoprobot.planning.fsiap.data;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Leitura dos ficheiros exportados pela Planning App (USLP18, NFR03):
 * export-robots.csv, export-stations.csv, export-orders-robot.csv e export-route.csv.
 * As paragens de cada sub-encomenda são os pontos "point on surface" (USLP07/USEI06).
 */
public final class Uslp18Data {

    public enum StopType { STATION, SHOP, ELEVATOR, DELIVERY }

    public record Robot(String robotId, double batteryPercent, String stationId,
                        double maxWeightKg, double maxVolumeL, boolean hasCooling) {}

    public record Station(String stationId, String name, double level, double longitude, double latitude) {}

    public record Stop(StopType type, String name, double level, double longitude, double latitude) {}

    public record SubOrder(String orderId, String subOrderId, String robotId,
                           String startTime, String deliveryTime, List<Stop> stops) {}

    private final Map<String, Robot> robots;
    private final Map<String, Station> stations;
    private final List<SubOrder> subOrders;

    private Uslp18Data(Map<String, Robot> robots, Map<String, Station> stations, List<SubOrder> subOrders) {
        this.robots = robots;
        this.stations = stations;
        this.subOrders = subOrders;
    }

    public static Uslp18Data load(Path dir) throws IOException {
        Map<String, Robot> robots = new LinkedHashMap<>();
        for (List<String> r : readCsv(dir.resolve("export-robots.csv"))) {
            robots.put(r.get(0), new Robot(r.get(0), parse(r.get(1)), r.get(3),
                    parse(r.get(6)), parse(r.get(7)), Boolean.parseBoolean(r.get(8).toLowerCase(Locale.ROOT))));
        }

        Map<String, Station> stations = new LinkedHashMap<>();
        for (List<String> r : readCsv(dir.resolve("export-stations.csv"))) {
            double[] lonLat = parseCoordinates(r.get(3));
            stations.put(r.get(0), new Station(r.get(0), r.get(1), parse(r.get(2)), lonLat[0], lonLat[1]));
        }

        Map<String, String[]> orderInfo = new LinkedHashMap<>();
        for (List<String> r : readCsv(dir.resolve("export-orders-robot.csv"))) {
            // sub-encomenda -> {encomenda, início, entrega, robô}
            orderInfo.put(r.get(1), new String[]{r.get(0), r.get(2), r.get(3), r.get(4)});
        }

        Map<String, List<Stop>> stopsBySubOrder = new LinkedHashMap<>();
        for (List<String> r : readCsv(dir.resolve("export-route.csv"))) {
            double[] lonLat = parseCoordinates(r.get(6));
            Stop stop = new Stop(StopType.valueOf(r.get(3).trim().toUpperCase(Locale.ROOT)),
                    r.get(4), parse(r.get(5)), lonLat[0], lonLat[1]);
            stopsBySubOrder.computeIfAbsent(r.get(1), k -> new ArrayList<>()).add(stop);
        }

        List<SubOrder> subOrders = new ArrayList<>();
        for (Map.Entry<String, String[]> e : orderInfo.entrySet()) {
            String[] info = e.getValue();
            List<Stop> stops = stopsBySubOrder.getOrDefault(e.getKey(), List.of());
            subOrders.add(new SubOrder(info[0], e.getKey(), info[3], info[1], info[2], List.copyOf(stops)));
        }
        return new Uslp18Data(robots, stations, subOrders);
    }

    public Map<String, Robot> robots() {
        return robots;
    }

    public Map<String, Station> stations() {
        return stations;
    }

    public List<SubOrder> subOrders() {
        return subOrders;
    }

    /** Coordenadas do elevador, retiradas da primeira paragem do tipo "elevator" das rotas. */
    public Stop elevatorLocation() {
        for (SubOrder so : subOrders) {
            for (Stop s : so.stops()) {
                if (s.type() == StopType.ELEVATOR) {
                    return s;
                }
            }
        }
        throw new IllegalStateException("No elevator stop found in export-route.csv.");
    }

    // ---------------------------------------------------------------- CSV

    static List<List<String>> readCsv(Path file) throws IOException {
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        List<List<String>> rows = new ArrayList<>();
        for (int i = 1; i < lines.size(); i++) { // salta o cabeçalho
            String line = lines.get(i);
            if (!line.isBlank()) {
                rows.add(splitCsvLine(line));
            }
        }
        return rows;
    }

    static List<String> splitCsvLine(String line) {
        List<String> fields = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\uFEFF') {
                continue; // BOM
            }
            if (c == '"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    cur.append('"');
                    i++;
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (c == ',' && !inQuotes) {
                fields.add(cur.toString().trim());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        fields.add(cur.toString().trim());
        return fields;
    }

    /** "(-8.655200, 41.180500)" -> {longitude, latitude}. */
    static double[] parseCoordinates(String text) {
        String clean = text.replace("(", "").replace(")", "").trim();
        String[] parts = clean.split(",");
        if (parts.length != 2) {
            throw new IllegalArgumentException("Invalid coordinates: " + text);
        }
        return new double[]{parse(parts[0]), parse(parts[1])};
    }

    private static double parse(String s) {
        return Double.parseDouble(s.trim());
    }
}
