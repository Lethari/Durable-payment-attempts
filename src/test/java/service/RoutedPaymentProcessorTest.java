package service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.Test;

import config.RiskConfig;
import config.RoutingConfig;
import domain.Transaction;
import history.InMemoryTxnHistory;
import payment.PaymentMethod;
import providers.PaymentProvider;
import providers.ProviderA;
import providers.ProviderB;
import risk.BasicRiskEvaluator;
import routing.DecisionLogger;
import routing.DefaultRoutingEngine;
import rules.BankSupportRule;
import rules.ConfiguredProviderRule;
import rules.FallbackRule;
import rules.RoutingRule;

class RoutedPaymentProcessorTest {

        // Test that the RoutedPaymentProcessor processes payments only after risk evaluation and provider routing succeed
        @Test
        void processesPaymentOnlyAfterRiskEvaluationAndProviderRoutingSucceed() {
                RoutingConfig routingConfig = new RoutingConfig();
                ProviderA providerA = new ProviderA();
                ProviderB providerB = new ProviderB();
                providerB.setAvailable(true);
                List<RoutingRule> rules = configuredRules(routingConfig);
        DefaultRoutingEngine routingEngine = new DefaultRoutingEngine(
                rules, List.of(providerA, providerB), routingConfig, new DecisionLogger());
        InMemoryTxnHistory history = new InMemoryTxnHistory();
        RoutedPaymentProcessor processor = new RoutedPaymentProcessor(
                new BasicRiskEvaluator(history, new RiskConfig(3, Duration.ofMinutes(2))),
                routingEngine,
                new PaymentProcessor());
        AtomicInteger paymentCalls = new AtomicInteger();
        PaymentMethod method = paymentMethod(paymentCalls, true);
        Transaction transaction = new Transaction(
                "TXN-ROUTED-1",
                new BigDecimal("2500.00"),
                "CAPITEC",
                "CUST-ROUTED",
                Instant.parse("2026-12-03T12:00:00Z"));

        assertEquals(PaymentAttemptResult.SUCCEEDED, processor.process(transaction, method));
        assertEquals(1, paymentCalls.get());
        assertEquals(1, history.findRecentTransactions(
                "CUST-ROUTED",
                transaction.getTimestamp().minusSeconds(1),
                transaction.getTimestamp()).size());
        }

        // Test that the RoutedPaymentProcessor does not process payments when no provider can route the bank
        @Test
        void doesNotProcessPaymentWhenNoProviderCanRouteTheBank() {
                RoutingConfig routingConfig = new RoutingConfig();
                DefaultRoutingEngine routingEngine = new DefaultRoutingEngine(
                configuredRules(routingConfig),
                List.of(new ProviderA(), new ProviderB()),
                routingConfig,
                new DecisionLogger());
        AtomicInteger paymentCalls = new AtomicInteger();
        RoutedPaymentProcessor processor = new RoutedPaymentProcessor(
                new BasicRiskEvaluator(
                        new InMemoryTxnHistory(), new RiskConfig(3, Duration.ofMinutes(2))),
                routingEngine,
                new PaymentProcessor());

        assertEquals(PaymentAttemptResult.DECLINED, processor.process(
                new Transaction(
                        "TXN-ROUTED-2",
                        new BigDecimal("500.00"),
                        "CAPITEC",
                        "CUST-ROUTED",
                        Instant.now()),
                paymentMethod(paymentCalls, true)));
        assertEquals(0, paymentCalls.get());
        }

        @Test
        void providerSuccessAndPaymentMethodDeclineProducesTerminalIndeterminateResult() {
                RoutingConfig routingConfig = new RoutingConfig();
                AtomicInteger providerCalls = new AtomicInteger();
                PaymentProvider provider = new PaymentProvider() {
                        @Override
                        public String getProviderId() {
                                return RoutingConfig.PROVIDER_A;
                        }

                        @Override
                        public boolean process(Transaction transaction) {
                                providerCalls.incrementAndGet();
                                return true;
                        }

                        @Override
                        public boolean isAvailable() {
                                return true;
                        }
                };
                DefaultRoutingEngine routingEngine = new DefaultRoutingEngine(
                        configuredRules(routingConfig),
                        List.of(provider),
                        routingConfig,
                        new DecisionLogger());
                RoutedPaymentProcessor processor = new RoutedPaymentProcessor(
                        new BasicRiskEvaluator(
                                new InMemoryTxnHistory(), new RiskConfig(3, Duration.ofMinutes(2))),
                        routingEngine,
                        new PaymentProcessor());
                AtomicInteger paymentCalls = new AtomicInteger();
                Transaction transaction = new Transaction(
                        "TXN-PROVIDER-SUCCEEDED-METHOD-DECLINED",
                        new BigDecimal("500.00"),
                        "FNB",
                        "CUST-RETRY",
                        Instant.parse("2026-12-03T12:00:00Z"));

                PaymentAttemptResult result = processor.process(
                        transaction, paymentMethod(paymentCalls, false));

                assertEquals(PaymentAttemptResult.INDETERMINATE, result);
                assertEquals(1, providerCalls.get());
                assertEquals(1, paymentCalls.get());
        }

        private List<RoutingRule> configuredRules(RoutingConfig config) {
                java.util.ArrayList<RoutingRule> rules = new java.util.ArrayList<>();
                rules.add(new BankSupportRule(1, config));
                config.getProviderRoutingPolicies().stream()
                        .map(ConfiguredProviderRule::new)
                        .forEach(rules::add);
                rules.add(new FallbackRule(99));
                return rules;
        }

        private PaymentMethod paymentMethod(AtomicInteger calls, boolean succeeds) {
                return new PaymentMethod() {
        
        @Override
                public boolean processPayment(BigDecimal amount) {
                        calls.incrementAndGet();
                        return succeeds;
        }

        @Override
                public String getPaymentType() {
                        return "TEST";
                }
        };
        }
}
