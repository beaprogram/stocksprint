package dev.beaprogram.stocksprint;

import java.util.Locale;

public final class CountRules {
    private CountRules() {}

    public record Observation(String actor, int quantity) {}
    public record Decision(String state, String actor, int quantity) {}

    public static Decision record(int expected, Observation previous, boolean complete, String observer, int quantity) {
        if (complete) throw new IllegalStateException("This item has already been reconciled.");
        String actor = observer.trim().toUpperCase(Locale.ROOT);
        if (!actor.matches("[A-Z]{2,6}")) throw new IllegalArgumentException("Enter 2–6 initials.");
        if (quantity < 0 || quantity > 99999) throw new IllegalArgumentException("Enter a whole quantity from 0 to 99999.");
        if (previous != null && previous.actor().equals(actor)) {
            throw new IllegalArgumentException("A different observer must recount this item.");
        }
        boolean accepted = previous == null ? quantity == expected : quantity == previous.quantity();
        return new Decision(accepted ? "Reconciled" : "Needs recount", actor, quantity);
    }
}
