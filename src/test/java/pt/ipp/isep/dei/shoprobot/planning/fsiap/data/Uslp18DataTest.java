package pt.ipp.isep.dei.shoprobot.planning.fsiap.data;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Uslp18DataTest {

    @Test
    void shouldSplitQuotedCsvFieldsAndCoordinates() {
        List<String> f = Uslp18Data.splitCsvLine(
                "\uFEFFS001,\"Estação Entrada Norte, near FNAC\",0.0,\"(-8.654843, 41.181305)\",10");
        assertEquals(5, f.size());
        assertEquals("S001", f.get(0));
        assertEquals("Estação Entrada Norte, near FNAC", f.get(1));
        assertArrayEquals(new double[]{-8.654843, 41.181305}, Uslp18Data.parseCoordinates(f.get(3)), 1e-12);
    }

    @Test
    void shouldLoadUslp18SampleFiles() throws Exception {
        Uslp18Data data = Uslp18Data.load(Path.of("data", "uslp18"));
        assertEquals(5, data.robots().size());
        assertEquals(6, data.stations().size());
        assertEquals(15, data.subOrders().size());
        assertTrue(data.robots().get("R0007").hasCooling());
        assertEquals(4, data.subOrders().get(0).stops().size());
        assertEquals(-8.6552, data.elevatorLocation().longitude(), 1e-9);
    }
}
