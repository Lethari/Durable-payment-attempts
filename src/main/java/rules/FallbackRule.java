package rules;

import java.util.Objects;

import domain.Transaction;

// Represents the policy for using a fallback after primary routing fails.
public class FallbackRule extends AbstractRoutingRule {

    public FallbackRule(int priority) {
        super(priority);
    }

    /**
     * Fallback eligibility requires the primary-routing outcome.
     */
    @Override
    public boolean matches(Transaction transaction) {
        Objects.requireNonNull(transaction, "Transaction cannot be null");
        return false;
    }

    @Override
    public boolean matchesFallback(Transaction transaction, PrimaryRoutingOutcome primaryRoutingOutcome) {
        Objects.requireNonNull(transaction, "Transaction cannot be null");
        Objects.requireNonNull(primaryRoutingOutcome, "Primary routing outcome cannot be null");
        return primaryRoutingOutcome == PrimaryRoutingOutcome.NO_PRIMARY_PROVIDER_QUALIFIED;
    }

    @Override
    public Type type() {
        return Type.FALLBACK;
    }

    @Override
    public String ruleId() {
        return "FALLBACK";
    }
}