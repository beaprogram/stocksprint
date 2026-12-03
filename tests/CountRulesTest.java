import dev.beaprogram.stocksprint.CountRules;

final class CountRulesTest {
    public static void main(String[] args) {
        assert CountRules.record(12, null, false, "ab", 12).state().equals("Reconciled");
        CountRules.Decision first = CountRules.record(12, null, false, "ab", 10);
        assert first.state().equals("Needs recount");
        var previous = new CountRules.Observation(first.actor(), first.quantity());
        try {
            CountRules.record(12, previous, false, "AB", 10);
            throw new AssertionError("same observer accepted");
        } catch (IllegalArgumentException expected) {
            assert expected.getMessage().contains("different observer");
        }
        assert CountRules.record(12, previous, false, "cd", 11).state().equals("Needs recount");
        assert CountRules.record(12, previous, false, "cd", 10).state().equals("Reconciled");
        try {
            CountRules.record(12, previous, true, "CD", 10);
            throw new AssertionError("closed item accepted");
        } catch (IllegalStateException expected) {
            assert expected.getMessage().contains("already");
        }
        System.out.println("StockSprint count rules passed");
    }
}
