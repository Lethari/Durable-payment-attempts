package routing;

import providers.PaymentProvider;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Result of a routing decision: which provider was chosen and why (Capstone 3 skeleton).
 */
public class RouteDecision {

    private final PaymentProvider selectedProvider;
    private final String reason;
    private final List<String> checkedRuleIds;
    private final boolean fallbackUsed;
    private final String transactionReference;

    public RouteDecision(
            PaymentProvider selectedProvider,
            String reason,
            List<String> checkedRuleIds,
            boolean fallbackUsed) {
        this(selectedProvider, reason, checkedRuleIds, fallbackUsed, null);
    }

    public RouteDecision(
            PaymentProvider selectedProvider,
            String reason,
            List<String> checkedRuleIds,
            boolean fallbackUsed,
            String transactionReference) {
        this.selectedProvider = selectedProvider;
        this.reason = reason;
        this.checkedRuleIds = checkedRuleIds != null
                ? new ArrayList<>(checkedRuleIds)
                : new ArrayList<>();
        this.fallbackUsed = fallbackUsed;
        this.transactionReference = transactionReference;
    }

    public PaymentProvider getSelectedProvider() {
        return selectedProvider;
    }

    public String getReason() {
        return reason;
    }

    public List<String> getCheckedRuleIds() {
        return Collections.unmodifiableList(checkedRuleIds);
    }

    /**
     * @deprecated Use {@link #getCheckedRuleIds()}; the list includes non-matching rules that were checked.
     */
    @Deprecated
    public List<String> getAppliedRules() {
        return getCheckedRuleIds();
    }

    public boolean isFallbackUsed() {
        return fallbackUsed;
    }

    public String getTransactionReference() {
        return transactionReference;
    }
}
