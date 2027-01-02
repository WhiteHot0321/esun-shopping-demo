package com.esun.shop.service;

import com.esun.shop.repository.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Cancels orders nobody paid for, so they stop holding stock and coupon quota (task 119). Off unless
 * {@code payment.timeout-minutes} is set: switching it on also cancels every older unpaid order. Does nothing while payments
 * are disabled, because then no order could ever be paid.
 *
 * Each order is its own transaction that re-checks the rule under the row lock, so several instances may run this at once.
 */
@Component
public class UnpaidOrderExpiryJob {
    private static final Logger log = LoggerFactory.getLogger(UnpaidOrderExpiryJob.class);
    static final int MIN_TIMEOUT_MINUTES = 5;
    private static final int BATCH = 100;

    private final OrderRepository orderRepository;
    private final OrderStatusService orderStatusService;
    private final PaymentGateway paymentGateway;
    private final int timeoutMinutes;

    public UnpaidOrderExpiryJob(OrderRepository orderRepository, OrderStatusService orderStatusService,
                                PaymentGateway paymentGateway,
                                @Value("${payment.timeout-minutes:0}") int timeoutMinutes) {
        // A typo must not silently cancel orders while buyers are still typing their card number.
        if (timeoutMinutes < 0 || (timeoutMinutes > 0 && timeoutMinutes < MIN_TIMEOUT_MINUTES)) {
            throw new IllegalStateException("payment.timeout-minutes must be 0 (off) or at least " + MIN_TIMEOUT_MINUTES);
        }
        this.orderRepository = orderRepository;
        this.orderStatusService = orderStatusService;
        this.paymentGateway = paymentGateway;
        this.timeoutMinutes = timeoutMinutes;
    }

    @Scheduled(initialDelayString = "${payment.timeout-check-interval-ms:60000}",
            fixedDelayString = "${payment.timeout-check-interval-ms:60000}")
    public void run() {
        if (timeoutMinutes == 0 || !paymentGateway.isEnabled()) return;
        int cancelled = 0;
        for (String orderId : orderRepository.findUnpaidPastDeadline(timeoutMinutes, BATCH)) {
            try {
                if (orderStatusService.cancelUnpaidPastDeadline(orderId, timeoutMinutes)) cancelled++;
            } catch (RuntimeException ex) {
                // One order (for example a lock timeout) must not stop the others; the next run tries it again.
                log.warn("Could not cancel unpaid order {}", orderId, ex);
            }
        }
        if (cancelled > 0) log.info("Cancelled {} unpaid orders older than {} minutes", cancelled, timeoutMinutes);
    }
}
