package routing;


public class DecisionLogger {

    /**
     * Logs the details of a routing decision for audit purposes.
     */
    public void log(RouteDecision decision) {
        if (decision == null) {
            throw new IllegalArgumentException("Route decision cannot be null.");
        }

        String providerId = decision.getSelectedProvider() == null
                            ?
                            "NO_PROVIDER_SELECTED"
                            :
                            decision.getSelectedProvider().getProviderId();
        System.out.println("[ROUTING AUDIT]"
                            + " transactionReference="
                            + (decision.getTransactionReference() == null
                                    ? "UNKNOWN"
                                    : decision.getTransactionReference())
                            + " provider=" + providerId
                            + " reason=" + decision.getReason()
                            + " checkedRuleIds=" + decision.getCheckedRuleIds()
                            + " fallback=" + decision.isFallbackUsed()
        );
    }
}