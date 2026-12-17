package app;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Scanner;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

import config.RiskConfig;
import config.RoutingConfig;
import domain.Customer;
import domain.Order;
import domain.Product;
import domain.Transaction;
import history.InMemoryTxnHistory;
import payment.CardPayment;
import payment.CashOnDelivery;
import payment.EftPayment;
import payment.PaymentMethod;
import providers.PaymentProvider;
import risk.BasicRiskEvaluator;
import routing.DecisionLogger;
import routing.DefaultRoutingEngine;
import rules.BankSupportRule;
import rules.ConfiguredProviderRule;
import rules.FallbackRule;
import rules.RoutingRule;
import service.PaymentProcessor;
import service.RoutedPaymentProcessor;

class PayNestApplicationTest {

    // Test to ensure that when a payment is declined, the user is returned to the menu and can select another payment method.
    @Test
    void declinedPaymentReturnsToMenuAndAllowsAnotherMethod() {
        AtomicInteger declinedAttempts = new AtomicInteger();
        PaymentMethod decliningMethod = new PaymentMethod() {
            @Override
            public boolean processPayment(BigDecimal amount) {
                declinedAttempts.incrementAndGet();
                return false;
            }

            @Override
            public String getPaymentType() {
                return "DECLINED";
            }
        };
        PaymentMethod succeedingMethod = new PaymentMethod() {
            @Override
            public boolean processPayment(BigDecimal amount) {
                assertEquals(new BigDecimal("25.00"), amount);
                return true;
            }

            @Override
            public String getPaymentType() {
                return "TEST";
            }
        };
        Order order = createOrder();
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        runCheckout("1\n2\n", order, List.of(decliningMethod, succeedingMethod), output);

        assertEquals(1, declinedAttempts.get());
        assertTrue(output.toString().contains("Payment failed via DECLINED"));
        assertTrue(output.toString().contains("Payment successful via TEST"));
        assertTrue(output.toString().contains("PAYNEST RECEIPT"));
    }

    @Test
    void doesNotRetryAfterProviderProcessedAnAttemptThatThePaymentMethodDeclined() {
        AtomicInteger declineCalls = new AtomicInteger();
        AtomicInteger retryCalls = new AtomicInteger();
        PaymentMethod decliningMethod = new PaymentMethod() {
            @Override
            public boolean processPayment(BigDecimal amount) {
                declineCalls.incrementAndGet();
                return false;
            }

            @Override
            public String getPaymentType() {
                return "DECLINED";
            }
        };
        PaymentMethod retryMethod = new PaymentMethod() {
            @Override
            public boolean processPayment(BigDecimal amount) {
                retryCalls.incrementAndGet();
                return true;
            }

            @Override
            public String getPaymentType() {
                return "RETRY";
            }
        };
        RoutingConfig routingConfig = new RoutingConfig();
        AtomicInteger providerCalls = new AtomicInteger();
        List<RoutingRule> rules = new java.util.ArrayList<>();
        rules.add(new BankSupportRule(1, routingConfig));
        routingConfig.getProviderRoutingPolicies().stream()
                .map(ConfiguredProviderRule::new)
                .forEach(rules::add);
        rules.add(new FallbackRule(99));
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
                rules, List.of(provider), routingConfig, new DecisionLogger());
        RoutedPaymentProcessor routedProcessor = new RoutedPaymentProcessor(
                new BasicRiskEvaluator(
                        new InMemoryTxnHistory(), new RiskConfig(3, Duration.ofMinutes(2))),
                routingEngine,
                new PaymentProcessor());
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        runRoutedCheckout(
                "1\n2\n",
                createOrder(),
                List.of(decliningMethod, retryMethod),
                routedProcessor,
                "FNB",
                output);

        String checkout = output.toString();
        assertEquals(1, declineCalls.get());
        assertEquals(1, providerCalls.get());
        assertEquals(0, retryCalls.get());
        assertEquals(1, checkout.split("Choose a payment method:", -1).length - 1);
        assertTrue(checkout.contains("Do not retry automatically"));
        assertTrue(checkout.contains("risk=LOW"));
        assertTrue(checkout.contains("providerProcessing=PROCESSED"));
        assertTrue(checkout.contains("paymentMethodOutcome=DECLINED"));
        assertTrue(checkout.contains("attemptOutcome=INDETERMINATE"));
        String paymentAuditLine = checkout.lines()
                .filter(line -> line.startsWith("[PAYMENT AUDIT]"))
                .findFirst()
                .orElseThrow();
        assertTrue(paymentAuditLine.contains("transactionReference=TXN-"));
        assertTrue(paymentAuditLine.contains("routeReason="));
        assertTrue(paymentAuditLine.contains("checkedRuleIds="));
        assertTrue(paymentAuditLine.contains("fallback=false"));
        assertFalse(checkout.contains("PAYNEST RECEIPT"));
    }

    // Test to ensure that an invalid selection is rejected and the customer can cancel the checkout process.
    @Test
    void invalidSelectionIsRejectedAndCustomerCanCancel() {
        AtomicInteger paymentAttempts = new AtomicInteger();
        PaymentMethod method = new PaymentMethod() {
            @Override
            public boolean processPayment(BigDecimal amount) {
                paymentAttempts.incrementAndGet();
                return true;
            }

            @Override
            public String getPaymentType() {
                return "TEST";
            }
        };
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        runCheckout("not a number\n0\n", createOrder(), List.of(method), output);

        assertEquals(0, paymentAttempts.get());
        assertTrue(output.toString().contains("Invalid selection."));
        assertTrue(output.toString().contains("Checkout cancelled."));
    }

    // Test to ensure that the Cash on Delivery payment method is not offered when the order total exceeds R1,000.00.
    @Test
    void cashOnDeliveryIsNotOfferedWhenOrderTotalExceedsOneThousand() {
        PaymentMethod otherMethod = new PaymentMethod() {
            @Override
            public boolean processPayment(BigDecimal amount) {
                return true;
            }

            @Override
            public String getPaymentType() {
                return "TEST";
            }
        };
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        runCheckout("2\n0\n", createOrder("1000.01"),
                List.of(new CashOnDelivery(), otherMethod), output);

        assertTrue(output.toString().contains("1) TEST"));
        assertFalse(output.toString().contains("Cash on Delivery"));
        assertTrue(output.toString().contains("Invalid selection."));
        assertTrue(output.toString().contains("Checkout cancelled."));
    }

    // Test to ensure that the Cash on Delivery payment method is offered when the order total is R1,000.00 or less.
    @Test
    void cashOnDeliveryIsOfferedWhenOrderTotalIsOneThousand() {
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        runCheckout("1\n", createOrder("1000.00"),
                List.of(new CashOnDelivery()), output);

        String checkout = output.toString();
        assertTrue(checkout.contains("1) Cash on Delivery"));
        assertTrue(checkout.contains("Amount to be collected: R1,000.00"));
        assertTrue(checkout.contains(
                "Order placed with Cash on Delivery. Payment will be collected on delivery."));
        assertFalse(checkout.contains("Payment successful via Cash on Delivery"));
    }

    @Test
    void cardCheckoutPassesOrderTotalAndPrintsReceiptAfterSuccess() {
        assertSuccessfulCheckout(
                new CardPayment("4242424242424242", "Lethabo", "12/30", "123"),
                "CARD",
                "Processing Card payment of R25.00");
    }

    @Test
    void eftCheckoutPassesOrderTotalAndPrintsReceiptAfterSuccess() {
        assertSuccessfulCheckout(
                new EftPayment("CAPITEC", "1234567890", "Lethabo"),
                "EFT",
                "Processing EFT payment of R25.00");
    }

    private void runCheckout(
            String selections, Order order, List<PaymentMethod> methods, ByteArrayOutputStream output) {
        PrintStream originalOut = System.out;
        try (Scanner input = new Scanner(
                new ByteArrayInputStream(selections.getBytes(StandardCharsets.UTF_8)));
                PrintStream capturedOut = new PrintStream(output, true, StandardCharsets.UTF_8)) {
            System.setOut(capturedOut);
            PayNestApplication.runCheckout(input, order, methods);
        } finally {
            System.setOut(originalOut);
        }
    }

    private void runRoutedCheckout(
            String selections,
            Order order,
            List<PaymentMethod> methods,
            RoutedPaymentProcessor routedProcessor,
            String bank,
            ByteArrayOutputStream output) {
        PrintStream originalOut = System.out;
        try (Scanner input = new Scanner(
                new ByteArrayInputStream(selections.getBytes(StandardCharsets.UTF_8)));
                PrintStream capturedOut = new PrintStream(output, true, StandardCharsets.UTF_8)) {
            System.setOut(capturedOut);
            PayNestApplication.runCheckout(input, order, methods, routedProcessor, bank);
        } finally {
            System.setOut(originalOut);
        }
    }

    private Order createOrder() {
        return createOrder("25.00");
    }

    private Order createOrder(String price) {
        Order order = new Order(1, new Customer(101, "Lethabo", "lethabo@email.com"));
        order.addItem(new Product(1, "Item", new BigDecimal(price)), 1);
        return order;
    }

    private void assertSuccessfulCheckout(
            PaymentMethod method, String paymentType, String processingMessage) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        runCheckout("1\n", createOrder(), List.of(method), output);

        String checkout = output.toString();
        assertTrue(checkout.contains(processingMessage));
        int successIndex = checkout.indexOf("Payment successful via " + paymentType);
        int receiptIndex = checkout.indexOf("PAYNEST RECEIPT");
        assertTrue(successIndex >= 0);
        assertTrue(receiptIndex > successIndex);
        assertTrue(checkout.contains("TOTAL: R25.00"));
        assertEquals(1, checkout.split("PAYNEST RECEIPT", -1).length - 1);
        assertFalse(checkout.contains("Payment Successful!"));
    }
}
