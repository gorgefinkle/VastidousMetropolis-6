import ch.k42.metropolis.commands.PlotworldContextPriority;
import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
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
        System.out.println("PASS: PlotWorld context-priority runtime probe (8 cases)");
    }

    private static void expect(ContextType expected, List<ContextType> contexts) {
        ContextType actual = PlotworldContextPriority.preferred(contexts);
        if (actual != expected) {
            throw new AssertionError("Expected " + expected + " for " + contexts + ", got " + actual);
        }
    }
}
