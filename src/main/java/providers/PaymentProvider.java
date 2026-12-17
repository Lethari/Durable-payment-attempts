package providers;

import java.math.BigDecimal;

import domain.Transaction;

// External payment rail
public interface PaymentProvider {

    String getProviderId();

    /**
     * Processes the transaction through this provider. A successful result means this
     * provider has processed the attempt; callers must not automatically retry it.
     *
     * @param transaction the transaction to process
     * @return true if provider processing succeeded
     */
    boolean process(Transaction transaction);

    /**
     * @return true if this provider supports processing the given amount
     */
    default boolean supportsAmount(BigDecimal amount) {
        return amount != null && amount.signum() > 0;
    }

    /**
     * @return true if this provider is currently available for routing
     */
    boolean isAvailable();
}
