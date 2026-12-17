package service;

import java.util.Objects;

import domain.Transaction;
import payment.PaymentMethod;
import risk.RiskEvaluator;
import risk.RiskLevel;
import routing.RouteDecision;
import routing.RoutingEngine;

public class RoutedPaymentProcessor {

    private final RiskEvaluator riskEvaluator;
    private final RoutingEngine routingEngine;
    private final PaymentProcessor paymentProcessor;

    public RoutedPaymentProcessor(
            RiskEvaluator riskEvaluator,
            RoutingEngine routingEngine,
            PaymentProcessor paymentProcessor) {
        this.riskEvaluator = Objects.requireNonNull(riskEvaluator, "Risk evaluator cannot be null");
        this.routingEngine = Objects.requireNonNull(routingEngine, "Routing engine cannot be null");
        this.paymentProcessor = Objects.requireNonNull(paymentProcessor, "Payment processor cannot be null");
    }

    // Processes a payment transaction using the appropriate payment method and routing logic.
    public PaymentAttemptResult process(Transaction transaction, PaymentMethod paymentMethod) {
        Objects.requireNonNull(transaction, "Transaction cannot be null");
        Objects.requireNonNull(paymentMethod, "Payment method cannot be null");

        if (!paymentMethod.requiresProcessorRouting()) {
            return paymentProcessor.processPayment(paymentMethod, transaction.getAmount())
                    ? PaymentAttemptResult.SUCCEEDED
                    : PaymentAttemptResult.DECLINED;
        }

        RiskLevel riskLevel = riskEvaluator.evaluate(transaction);
        System.out.println("Risk level: " + riskLevel);

        if (!paymentMethod.isAvailableFor(transaction.getAmount())) {
            paymentProcessor.processPayment(paymentMethod, transaction.getAmount());
            logAttempt(transaction, riskLevel, null, "NOT_SELECTED",
                    ProviderProcessingStatus.NOT_ATTEMPTED, PaymentMethodOutcome.UNAVAILABLE,
                    PaymentAttemptResult.DECLINED);
            return PaymentAttemptResult.DECLINED;
        }

        RouteDecision decision = routingEngine.route(transaction);
        if (decision.getSelectedProvider() == null) {
            System.out.println("Payment not processed: " + decision.getReason());
            logAttempt(transaction, riskLevel, decision, "NOT_SELECTED",
                    ProviderProcessingStatus.NOT_ATTEMPTED, PaymentMethodOutcome.NOT_ATTEMPTED,
                    PaymentAttemptResult.DECLINED);
            return PaymentAttemptResult.DECLINED;
        }

        String providerId = decision.getSelectedProvider().getProviderId();
        if (!decision.getSelectedProvider().process(transaction)) {
            System.out.println("Payment not processed by " + providerId);
            logAttempt(transaction, riskLevel, decision, providerId,
                    ProviderProcessingStatus.NOT_PROCESSED, PaymentMethodOutcome.NOT_ATTEMPTED,
                    PaymentAttemptResult.DECLINED);
            return PaymentAttemptResult.DECLINED;
        }

        boolean paymentSucceeded = paymentProcessor.processPayment(paymentMethod, transaction.getAmount());
        PaymentAttemptResult result = paymentSucceeded
                ? PaymentAttemptResult.SUCCEEDED
                : PaymentAttemptResult.INDETERMINATE;
        logAttempt(transaction, riskLevel, decision, providerId, ProviderProcessingStatus.PROCESSED,
                paymentSucceeded ? PaymentMethodOutcome.SUCCEEDED : PaymentMethodOutcome.DECLINED, result);
        return result;
    }

    private enum ProviderProcessingStatus {
        NOT_ATTEMPTED,
        NOT_PROCESSED,
        PROCESSED
    }

    private enum PaymentMethodOutcome {
        NOT_ATTEMPTED,
        UNAVAILABLE,
        SUCCEEDED,
        DECLINED
    }

    private void logAttempt(
            Transaction transaction,
            RiskLevel riskLevel,
            RouteDecision decision,
            String providerId,
            ProviderProcessingStatus providerProcessingStatus,
            PaymentMethodOutcome paymentMethodOutcome,
            PaymentAttemptResult result) {
        String routeReason = decision == null ? "NOT_ROUTED" : decision.getReason();
        String checkedRuleIds = decision == null ? "[]" : decision.getCheckedRuleIds().toString();
        boolean fallbackUsed = decision != null && decision.isFallbackUsed();
        System.out.println("[PAYMENT AUDIT]"
                + " transactionReference=" + transaction.getTransactionReference()
                + " risk=" + riskLevel
                + " provider=" + providerId
                + " providerProcessing=" + providerProcessingStatus
                + " paymentMethodOutcome=" + paymentMethodOutcome
                + " attemptOutcome=" + result
                + " routeReason=" + routeReason
                + " checkedRuleIds=" + checkedRuleIds
                + " fallback=" + fallbackUsed);
    }
}
