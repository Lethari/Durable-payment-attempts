# PayNest Demo

## Overview

PayNest is a plain Java checkout demo. It creates an order, prompts the customer to select a payment rail, processes the order total through a shared `PaymentMethod` interface, and prints a receipt after successful payment.

Currency calculations use `BigDecimal` to avoid floating-point rounding errors. The order total is the sum of each item's price multiplied by its quantity.

## Prerequisites

- Java 21
- Maven Wrapper (`mvnw` and `mvnw.cmd` are included)
- No payment gateway SDKs or external services are used; payments are simulated.

## Run the application

### Windows (PowerShell)

```powershell
.\mvnw.cmd clean package
java -jar target/merchant-order-desk-and-catalogue-engine-1.0.0-SNAPSHOT.jar
```

### macOS / Linux

```bash
./mvnw clean package
java -jar target/merchant-order-desk-and-catalogue-engine-1.0.0-SNAPSHOT.jar
```

The application builds a demo order with a total of R17,300.00 and prompts for a payment method. Enter the number for Card, EFT, or Wallet, or enter `0` to cancel. Cash on Delivery is only offered when the order total is positive and no more than R1,000.00; it is therefore excluded from the default demo order. Invalid selections are rejected. If a payment is declined, checkout returns to the menu so another method can be selected or checkout can be cancelled.

The payment credentials and outcomes are sample data supplied by `PaymentMethodFactory`; this demo does not collect real card, bank, or wallet details.

## Example

For the default order, the menu and a successful EFT checkout look like this (the customer enters `2`):

```text
Choose a payment method:
1) CARD
2) EFT
3) WALLET
0) Cancel checkout
Selection: 2
Processing EFT payment of R17,300.00
Bank: CAPITEC
Account Holder: Lethabo
Account Number: **** 7890
Payment successful via EFT
Amount: R17,300.00

Checkout complete. Printing receipt...

=================================
 PAYNEST RECEIPT
=================================
Order ID: 101
Customer: Lethabo
---------------------------------
PS5 x1 R15,600.00
Controller x2 R1,700.00
---------------------------------
TOTAL: R17,300.00
=================================
```

## Design

`PaymentMethod` defines the common payment contract, including processing an amount, identifying the rail, and reporting whether it is available for that amount. `AbstractPaymentMethod` centralizes positive-amount validation. `CardPayment`, `EftPayment`, `WalletPayment`, and `CashOnDelivery` extend it with rail-specific behavior. The demo wallet starts with a configured balance of R20,000.00, declines payments above that balance, and deducts successful payments. Cash on Delivery retains its own order-total limit. `PaymentProcessor` checks availability and processes payments through the common contract, while `Order` remains responsible for calculating the order total.

This keeps rail-specific behavior out of order arithmetic. Adding a payment rail will require extending `AbstractPaymentMethod` with its rail-specific behavior and wiring it into the composition root (`PaymentMethodFactory`), rather than changing `Order`.

`RandFormatter` keeps Rand amounts consistent across the order, payment rails, processor, and receipt.

The payment relationships are:

```mermaid
classDiagram
    class PaymentMethod {
        <<interface>>
        +processPayment(amount) boolean
        +isAvailableFor(amount) boolean
        +getPaymentType() String
        +getSuccessMessage() String
    }
    class AbstractPaymentMethod
    class CardPayment
    class EftPayment
    class WalletPayment
    class CashOnDelivery
    class PaymentProcessor {
        +processPayment(method, amount) boolean
    }
    PaymentMethod <|.. AbstractPaymentMethod
    AbstractPaymentMethod <|-- CardPayment
    AbstractPaymentMethod <|-- EftPayment
    AbstractPaymentMethod <|-- WalletPayment
    AbstractPaymentMethod <|-- CashOnDelivery
    PaymentProcessor --> PaymentMethod : processes
```

Successful Card, EFT, and Wallet transactions report that payment was received. Cash on Delivery instead confirms that the order was placed and the amount will be collected on delivery.

## Processor routing and risk

The customer still chooses a payment method (Card, EFT, or Wallet); processor selection is automatic and independent. At checkout, the application creates a bank-scoped `Transaction` from the actual order total, demo bank (`CAPITEC`), and customer ID. The routed payment processor scores and routes that attempt before calling the selected provider and payment method. A HIGH risk label is recorded and displayed for downstream review; it does not itself decline the payment. Cash on Delivery is not bank-scoped and bypasses processor routing.

Routing proceeds in phases:

1. `BANK_SUPPORT` rejects unsupported banks immediately; fallback is never considered for them.
2. Provider-selection rules are considered by ascending priority. If priorities tie, rule IDs sort alphabetically. Each checked rule is recorded, including rules that do not match. The first configured, bank-supporting, available provider wins.
3. If no primary provider qualifies, fallback rules are evaluated by priority with the primary-routing result as context. `FallbackRule` applies only when no primary provider qualified. A fallback provider is chosen from `RoutingConfig.providerPriority`; `fallbackUsed` is true only when one is selected. If none qualifies, the decision reason lists each candidate and why it was rejected.

`RoutingConfig.providerRoutingPolicies` defines each provider-selection rule's ID, priority, provider, and inclusive/exclusive amount bounds. The defaults route amounts up to and including R1,000.00 to Provider A and amounts above that to Provider B; adding a new policy does not require adding a fixed amount category or changing a rule class. Bank support is checked against the configured bank list intersected with the providers supplied to the engine.

Two reproducible default-configuration traces (the demo enables Provider B) as below. Timestamps are UTC; run each trace with a fresh history for `CUST-101` so the stated risk result is deterministic:

```text
Input: reference=TXN-README-001, timestamp=2026-12-10T10:00:00Z, amount=R800.00, bank=FNB, customer=CUST-101
Prior attempts for CUST-101 in the previous 2 minutes: 0 (frequency limit: 3)
Expected risk: LOW (amount is at most R1,000.00; frequency limit not reached)
Provider availability: Provider A=available, Provider B=available
Rules checked: BANK_SUPPORT (supported); LOW_AMOUNT_PROVIDER_A (matched); PROVIDER_AVAILABILITY
Reason: LOW_AMOUNT_PROVIDER_A selected PROVIDER_A (priority 2); bank support and availability checks passed.
Selected provider: PROVIDER_A
Fallback used: false

Input: reference=TXN-README-002, timestamp=2026-12-10T10:00:00Z, amount=R500.00, bank=CAPITEC, customer=CUST-101
Prior attempts for CUST-101 in the previous 2 minutes: 0 (frequency limit: 3)
Expected risk: LOW (amount is at most R1,000.00; frequency limit not reached)
Provider availability: Provider A=available, Provider B=available
Rules checked: BANK_SUPPORT (supported); LOW_AMOUNT_PROVIDER_A (matched, but Provider A does not support CAPITEC); HIGH_AMOUNT_PROVIDER_B (not matched); FALLBACK (matched); PROVIDER_AVAILABILITY
Reason: No primary provider qualified: PROVIDER_A does not support bank CAPITEC. Fallback rule FALLBACK selected PROVIDER_B using configured provider priority.
Selected provider: PROVIDER_B
Fallback used: true
```

The decision logger emits the transaction reference, selected provider, reason, ordered `checkedRuleIds` trace, and fallback flag for each route decision. The trace includes checked rules even when their conditions did not match. The paired payment-audit entry uses the same reference and includes the risk label, provider-processing status (`NOT_ATTEMPTED`, `NOT_PROCESSED`, or `PROCESSED`), payment-method outcome, final attempt outcome, route reason, checked rules, and fallback flag. Each provider's successful `process` result means the provider has processed that attempt, not merely selected or reserved it. If the payment method declines, the result is indeterminate: checkout stops and does not automatically retry; verify the attempt using its transaction reference before starting another payment. A provider failure means it did not process the attempt, so checkout may offer another payment method.

`RiskConfig` controls LOW/MEDIUM/HIGH amount limits and the transaction-frequency window and count. By default, amounts through R1,000.00 are LOW, amounts above R1,000.00 to R10,000.00 are MEDIUM, and larger amounts are HIGH. Three transactions for one customer within two minutes result in HIGH risk. Frequency is evaluated per customer before the current attempt is added to history; attempts are recorded regardless of their eventual payment outcome. The demo enables Provider B explicitly; provider availability can be toggled to exercise fallback and no-route outcomes. Production code should obtain the bank identifier and provider availability from its payment instruction and operations configuration rather than the demo values.

## Project structure

```text
unified-payment-system/
├── src/
│   ├── main/
│   │   └── java/
│   │       ├── app/
│   │       │   └── PayNestApplication.java
│   │       ├── config/
│   │       │   ├── ApplicationConfig.java
│   │       │   ├── ProviderRoutingPolicy.java
│   │       │   ├── RiskConfig.java
│   │       │   └── RoutingConfig.java
│   │       ├── domain/
│   │       │   ├── Customer.java
│   │       │   ├── Order.java
│   │       │   ├── OrderItem.java
│   │       │   ├── Product.java
│   │       │   └── Transaction.java
│   │       ├── history/
│   │       │   ├── InMemoryTxnHistory.java
│   │       │   └── TransactionHistoryProvider.java
│   │       ├── money/
│   │       │   └── RandFormatter.java
│   │       ├── payment/
│   │       │   ├── AbstractPaymentMethod.java
│   │       │   ├── CardPayment.java
│   │       │   ├── CashOnDelivery.java
│   │       │   ├── EftPayment.java
│   │       │   ├── PaymentMethod.java
│   │       │   └── WalletPayment.java
│   │       ├── providers/
│   │       │   ├── PaymentProvider.java
│   │       │   ├── ProviderA.java
│   │       │   └── ProviderB.java
│   │       ├── risk/
│   │       │   ├── BasicRiskEvaluator.java
│   │       │   └── RiskLevel.java
│   │       ├── routing/
│   │       │   ├── DefaultRoutingEngine.java
│   │       │   ├── DecisionLogger.java
│   │       │   └── RouteDecision.java
│   │       ├── rules/
│   │       │   ├── ConfiguredProviderRule.java
│   │       │   ├── BankSupportRule.java
│   │       │   └── FallbackRule.java
│   │       ├── service/
│   │       │   ├── OrderService.java
│   │       │   ├── PaymentMethodFactory.java
│   │       │   ├── PaymentProcessor.java
│   │       │   ├── ProductCatalog.java
│   │       │   └── RoutedPaymentProcessor.java
│   │       └── summary/
│   │           └── ReceiptPrinter.java
│   └── test/
│       └── java/
│           ├── app/
│           │   └── PayNestApplicationTest.java
│           ├── domain/
│           │   ├── OrderTest.java
│           │   └── TransactionTest.java
│           ├── history/
│           │   └── InMemoryTxnHistoryTest.java
│           ├── payment/
│           │   └── WalletPaymentTest.java
│           ├── risk/
│           │   ├── BasicRiskEvaluatorTest.java
│           │   └── RiskConfigTest.java
│           ├── routing/
│           │   └── DefaultRoutingEngineTest.java
│           └── service/
│               └── RoutedPaymentProcessorTest.java
├── mvnw
├── mvnw.cmd
├── pom.xml
└── README.md
```

## Tests

The JUnit tests cover checkout and payment behavior, transaction validation, configurable risk tiers and velocity, routing priority including alphabetical tie-breaking, amount boundaries, provider availability fallback, complete rule traces, and that checkout processing stops when no provider is eligible.
69 tests, 0 failures, 0 errors, 0 skipped.

### Windows

```powershell
.\mvnw.cmd test
```

### macOS / Linux

```bash
./mvnw test
```
