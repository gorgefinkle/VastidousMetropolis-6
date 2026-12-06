import ch.k42.metropolis.commands.PlotworldContextPriority;
import ch.k42.metropolis.commands.PlotworldCatalogPolicy;
import ch.k42.metropolis.commands.SchematicPlotLayout;
import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.enums.SchematicType;
import java.util.List;

/** Executable priority regression probe; run after the production classes compile. */
public final class PlotworldContextPriorityProbe {
    public static void main(String[] args) {
        expect(ContextType.HIGHRISE,
                List.of(ContextType.RESIDENTIAL, ContextType.LOWRISE,
                        ContextType.MIDRISE, ContextType.HIGHRISE));
        expect(ContextType.MIDRISE,
                List.of(ContextType.RESIDENTIAL, ContextType.LOWRISE, ContextType.MIDRISE));
        expect(ContextType.INDUSTRIAL,
                List.of(ContextType.RESIDENTIAL, ContextType.LOWRISE, ContextType.INDUSTRIAL));
        expect(ContextType.LOWRISE,
                List.of(ContextType.RESIDENTIAL, ContextType.LOWRISE));
        expect(ContextType.RESIDENTIAL,
                List.of(ContextType.DENSERESIDENTIAL));
        expect(ContextType.RESIDENTIAL,
                List.of(ContextType.DENSERESIDENTIAL, ContextType.RESIDENTIAL));
        expect(ContextType.INDUSTRIAL,
                List.of(ContextType.INDUSTRIAL));
        expect(ContextType.UNDEFINED, List.of(ContextType.UNDEFINED));
        expect(ContextType.OCEAN, List.of(ContextType.LOWRISE, ContextType.OCEAN));
        expectCatalogue("BUILD", SchematicType.BUILD,
                List.of(ContextType.RESIDENTIAL, ContextType.HIGHRISE));
        expectCatalogue("BOAT", SchematicType.BUILD, List.of(ContextType.OCEAN));
        if (!"BOAT".equals(PlotworldCatalogPolicy.catalogueKey(
                SchematicType.BUILD, List.of(ContextType.LOWRISE), "DEEP"))) {
            throw new AssertionError("A configured ocean depth tier must classify a BUILD schematic as BOAT even if OCEAN was omitted.");
        }
        if (PlotworldCatalogPolicy.preferredContext("BUILD",
                List.of(ContextType.LOWRISE, ContextType.OCEAN)) != ContextType.OCEAN) {
            throw new AssertionError("OCEAN must override land zoning labels in mixed-context configs.");
        }
        expectCatalogue("TYPE:ROAD", SchematicType.ROAD, List.of(ContextType.STREET));
        expectCatalogue("TYPE:HIGHWAY", SchematicType.HIGHWAY, List.of(ContextType.HIGHWAY));
        expectCatalogue("TYPE:FILLER", SchematicType.FILLER, List.of(ContextType.RESIDENTIAL));
        if (PlotworldCatalogPolicy.preferredContext("TYPE:FILLER",
                List.of(ContextType.RESIDENTIAL, ContextType.HIGHRISE)) != ContextType.HIGHRISE) {
            throw new AssertionError("FILLER must use the same district hierarchy as BUILD");
        }
        expectCatalogue("BOAT", SchematicType.BUILD, List.of(ContextType.OCEAN, ContextType.HIGHRISE));
        verifyBoatDepthOrdering();
        System.out.println("PASS: PlotWorld catalogue/context runtime probe (16 cases)");
    }

    private static void verifyBoatDepthOrdering() {
        List<SchematicPlotLayout.Request> boats = List.of(
                boat("deep", "deep"), boat("shore", "shore"),
                boat("unrestricted", null), boat("mid", "mid"));
        List<String> actual = new SchematicPlotLayout().plan(boats).slots.stream()
                .map(slot -> slot.request.stableKey).toList();
        List<String> expected = List.of("shore", "mid", "deep", "unrestricted");
        if (!actual.equals(expected)) {
            throw new AssertionError("Expected boats sorted by depth tier " + expected + ", got " + actual);
        }
    }

    private static SchematicPlotLayout.Request boat(String key, String tier) {
        return new SchematicPlotLayout.Request(key, key, ContextType.OCEAN, SchematicType.BUILD,
                16, 8, 16, false, 0, tier);
    }

    private static void expectCatalogue(String expected, SchematicType type, List<ContextType> contexts) {
        String actual = PlotworldCatalogPolicy.catalogueKey(type, contexts);
        if (!expected.equals(actual)) {
            throw new AssertionError("Expected catalogue " + expected + " for " + type + " " + contexts
                    + ", got " + actual);
        }
    }

    private static void expect(ContextType expected, List<ContextType> contexts) {
        ContextType actual = PlotworldContextPriority.preferred(contexts);
        if (actual != expected) {
            throw new AssertionError("Expected " + expected + " for " + contexts + ", got " + actual);
        }
    }
}
