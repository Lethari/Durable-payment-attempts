package rules;

import domain.Transaction;

import java.util.List;
import java.util.Optional;

import providers.PaymentProvider;

/**
 * A rule that may influence which payment provider is selected (Capstone 3).
 */
public interface RoutingRule {

    enum Type {
        BANK_SUPPORT,
        PROVIDER_SELECTION,
        FALLBACK
    }

    enum PrimaryRoutingOutcome {
        PRIMARY_PROVIDER_QUALIFIED,
        NO_PRIMARY_PROVIDER_QUALIFIED
    }

    /**
     * @param transaction the transaction being routed
     * @return true if this rule applies to the transaction
     */
    boolean matches(Transaction transaction);

    default boolean matches(Transaction transaction, List<PaymentProvider> providers) {
        return matches(transaction);
    }

    /**
     * Evaluates fallback-specific policy using the result of primary routing.
     */
    default boolean matchesFallback(Transaction transaction, PrimaryRoutingOutcome primaryRoutingOutcome) {
        return matches(transaction);
    }

    Type type();

    String ruleId();

    default Optional<String> providerId(Transaction transaction) {
        return Optional.empty();
    }

    /**
     * Lower numbers are evaluated first within a rule type.
     *
     * @return priority value for ordering rules
     */
    int priority();
}
