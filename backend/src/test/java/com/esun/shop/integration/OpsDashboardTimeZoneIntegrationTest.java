package com.esun.shop.integration;

import com.esun.shop.model.ShopOrder;
import com.esun.shop.repository.OrderRepository;
import com.esun.shop.repository.PaymentRepository;
import com.esun.shop.service.DashboardWindow;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Contract behind the admin dashboard's "today" window: both kinds of timestamp it filters on hold the Asia/Taipei wall
 * clock (docs/tasks/092). {@code shop_order.created_at} is written by the DB default (MySQL server zone) and the payment
 * columns by {@code LocalDateTime.now()} (JVM zone). If either side is reconfigured, this fails instead of the
 * dashboard's counts silently shifting by hours.
 *
 * Raw values are read with {@code CAST(... AS CHAR)} so the JDBC driver's own zone handling cannot hide what the
 * database actually holds.
 */
class OpsDashboardTimeZoneIntegrationTest extends AbstractMySqlIntegrationTest {
    private static final Duration TOLERANCE = Duration.ofMinutes(5);
    private static final DateTimeFormatter RAW = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss[.SSS]");

    @Autowired OrderRepository orderRepository;
    @Autowired PaymentRepository paymentRepository;
    @Autowired JdbcTemplate jdbc;

    private String orderId;

    @BeforeEach
    void insertOrder() {
        orderId = "TZ-" + UUID.randomUUID().toString().substring(0, 12);
        ShopOrder order = new ShopOrder();
        order.setOrderId(orderId);
        order.setMemberId("tz-test@example.com");
        order.setPrice(new BigDecimal("100.00"));
        order.setPayStatus(0);
        orderRepository.insertOrder(order, null);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM payment WHERE order_id = ?", orderId);
        jdbc.update("DELETE FROM shop_order WHERE order_id = ?", orderId);
    }

    @Test
    void shopOrderCreatedAtHoldsTaipeiWallClock() {
        assertNowInTaipei("shop_order.created_at", raw("SELECT CAST(created_at AS CHAR) FROM shop_order WHERE order_id = ?"));
    }

    @Test
    void paymentTimestampsHoldTaipeiWallClock() {
        paymentRepository.insert(orderId, "TZ" + orderId, "TEST", new BigDecimal("100.00"));

        assertNowInTaipei("payment.created_at", raw("SELECT CAST(created_at AS CHAR) FROM payment WHERE order_id = ?"));
        assertNowInTaipei("payment.updated_at", raw("SELECT CAST(updated_at AS CHAR) FROM payment WHERE order_id = ?"));
    }

    private LocalDateTime raw(String sql) {
        return LocalDateTime.parse(jdbc.queryForObject(sql, String.class, orderId), RAW);
    }

    private void assertNowInTaipei(String column, LocalDateTime stored) {
        LocalDateTime expected = LocalDateTime.now(DashboardWindow.BUSINESS_ZONE);
        Duration drift = Duration.between(stored, expected).abs();
        assertThat(drift)
                .as("%s stored %s but Taipei wall-clock now is %s (drift %s); dashboard 'today' would shift",
                        column, stored, expected, drift)
                .isLessThanOrEqualTo(TOLERANCE);
    }
}
