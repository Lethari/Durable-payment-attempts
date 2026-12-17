package app;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;
import java.util.UUID;

import config.ApplicationConfig;
import config.RiskConfig;
import config.RoutingConfig;
import domain.Customer;
import domain.Order;
import domain.Transaction;
import history.InMemoryTxnHistory;
import history.TransactionHistoryProvider;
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
import service.OrderService;
import service.PaymentAttemptResult;
import service.PaymentMethodFactory;
import service.PaymentProcessor;
import service.ProductCatalog;
import service.RoutedPaymentProcessor;
import summary.ReceiptPrinter;


public class PayNestApplication {
    public PayNestApplication() {
    }

    public static void main(String[] args) {

        ApplicationConfig appConfig = new ApplicationConfig();
        RoutingConfig config = appConfig.geRoutingConfig();
        RiskConfig riskConfig = appConfig.getRiskConfig();

        TransactionHistoryProvider historyProvider = new InMemoryTxnHistory();
        BasicRiskEvaluator riskEvaluator = new BasicRiskEvaluator(historyProvider, riskConfig);
        DecisionLogger decisionLogger = new DecisionLogger();

        List<RoutingRule> rules = new ArrayList<>();
        rules.add(new BankSupportRule(1, config));
        config.getProviderRoutingPolicies().stream()
                .map(ConfiguredProviderRule::new)
                .forEach(rules::add);
        rules.add(new FallbackRule(99));

        ProviderA providerA = new ProviderA();
        ProviderB providerB = new ProviderB();
        providerB.setAvailable(true);
        List<PaymentProvider> providers = List.of(providerA, providerB);
        DefaultRoutingEngine routingEngine = new DefaultRoutingEngine(
            rules,
            providers,
            config,
            decisionLogger
        );
        RoutedPaymentProcessor routedPaymentProcessor = new RoutedPaymentProcessor(
                riskEvaluator,
                routingEngine,
                new PaymentProcessor());

        // Simulate order creation and checkout process
        OrderService orderService = new OrderService();
        ProductCatalog productCatalog = new ProductCatalog();
        Customer customer = new Customer(101, "Lethabo", "lethabo@email.com");
        Order order = orderService.createOrder(customer);
        orderService.addProductToOrder(order, productCatalog.findById(1), 1);
        orderService.addProductToOrder(order, productCatalog.findById(2), 2);

        List<PaymentMethod> availableMethods = PaymentMethodFactory.getAvailableMethods();
        runCheckout(new Scanner(System.in), order, availableMethods, routedPaymentProcessor, "CAPITEC");
    }

    // Method handles the checkout process, prompting the user to select a payment method and processing the payment.
    static void runCheckout(Scanner input, Order order, List<PaymentMethod> availableMethods) {
        runCheckout(input, order, availableMethods, null, null);
    }

    static void runCheckout(
            Scanner input,
            Order order,
            List<PaymentMethod> availableMethods,
            RoutedPaymentProcessor routedPaymentProcessor,
            String bankIdentifier) {
        PaymentProcessor paymentProcessor = new PaymentProcessor();
        ReceiptPrinter printer = new ReceiptPrinter();

        if ((routedPaymentProcessor == null) != (bankIdentifier == null)) {
            throw new IllegalArgumentException("Routing processor and bank identifier must be supplied together");
        }

        while (true) {
            BigDecimal orderTotal = order.calculateTotal();
            List<PaymentMethod> eligibleMethods = availableMethods.stream()
                    .filter(method -> method.isAvailableFor(orderTotal))
                    .toList();
            PaymentMethod paymentMethod = promptForPaymentMethod(input, eligibleMethods);
            if (paymentMethod == null) {
                System.out.println("Checkout cancelled.");
                return;
            }

            PaymentAttemptResult attemptResult;
            if (routedPaymentProcessor == null) {
                attemptResult = paymentProcessor.processPayment(paymentMethod, orderTotal)
                        ? PaymentAttemptResult.SUCCEEDED
                        : PaymentAttemptResult.DECLINED;
            } else {
                Transaction transaction = new Transaction(
                        "TXN-" + UUID.randomUUID(),
                        orderTotal,
                        bankIdentifier,
                        String.valueOf(order.getCustomer().getId()),
                        Instant.now());
                attemptResult = routedPaymentProcessor.process(transaction, paymentMethod);
                if (attemptResult == PaymentAttemptResult.INDETERMINATE) {
                    System.out.println("The provider processed transaction "
                            + transaction.getTransactionReference()
                            + " but the payment method declined. Do not retry automatically; "
                            + "verify the transaction status first.");
                    return;
                }
            }

            if (attemptResult == PaymentAttemptResult.SUCCEEDED) {
                System.out.println("\nCheckout complete. Printing receipt...\n");
                printer.print(order);
                return;
            }

            System.out.println("Please choose another payment method or cancel checkout.");
        }
    }

    /**
     * Prompts the user to select a payment method from the list of available methods.
     *
     * @param input           The scanner to read user input.
     * @param availableMethods The list of available payment methods.
     * COD unavailable for orders above R1000.00, so it will not be listed if the order total exceeds this amount.
     * @return The selected payment method, or null if the user cancels the checkout.
     */
    private static PaymentMethod promptForPaymentMethod(
            Scanner input, List<PaymentMethod> availableMethods) {
        while (true) {
            System.out.println("Choose a payment method:");
            for (int i = 0; i < availableMethods.size(); i++) {
                String paymentType = availableMethods.get(i).getPaymentType().replace('_', ' ');
                System.out.printf("%d) %s%n", i + 1, paymentType);
            }
            System.out.println("0) Cancel checkout");
            System.out.print("Selection: ");

            if (!input.hasNextLine()) {
                return null;
            }

            String selection = input.nextLine().trim();
            int option;
            try {
                option = Integer.parseInt(selection);
            } catch (NumberFormatException exception) {
                System.out.println("Invalid selection. Enter a listed number.");
                continue;
            }

            if (option == 0) {
                return null;
            }
            if (option >= 1 && option <= availableMethods.size()) {
                return availableMethods.get(option - 1);
            }
            System.out.println("Invalid selection. Enter a listed number.");
        }
    }
}