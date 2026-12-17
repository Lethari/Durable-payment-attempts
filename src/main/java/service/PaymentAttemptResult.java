package service;

/**
 * Overall outcome of a payment attempt. INDETERMINATE requires checking provider
 * status before another attempt can safely be made.
 */
public enum PaymentAttemptResult {
    SUCCEEDED,
    DECLINED,
    INDETERMINATE
}
