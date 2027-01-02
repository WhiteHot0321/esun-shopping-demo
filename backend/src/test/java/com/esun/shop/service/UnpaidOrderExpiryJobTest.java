package com.esun.shop.service;

import com.esun.shop.repository.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class UnpaidOrderExpiryJobTest {
    private final OrderRepository orders = mock(OrderRepository.class);
    private final OrderStatusService statuses = mock(OrderStatusService.class);
    private final PaymentGateway gateway = mock(PaymentGateway.class);

    @BeforeEach
    void paymentsAreEnabled() {
        when(gateway.isEnabled()).thenReturn(true);
    }

    @Test
    void isOffByDefaultAndWhilePaymentsAreDisabled() {
        job(0).run();
        when(gateway.isEnabled()).thenReturn(false);
        job(60).run();
        verifyNoInteractions(orders, statuses);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 1, 4})
    void refusesAWindowThatWouldCancelOrdersWhileBuyersPay(int minutes) {
        assertThatThrownBy(() -> job(minutes)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("payment.timeout-minutes");
    }

    @Test
    void oneFailingOrderDoesNotStopTheOthers() {
        when(orders.findUnpaidPastDeadline(eq(60), anyInt())).thenReturn(List.of("A", "B"));
        when(statuses.cancelUnpaidPastDeadline("A", 60)).thenThrow(new IllegalStateException("lock timeout"));

        assertThatCode(() -> job(60).run()).doesNotThrowAnyException();

        verify(statuses).cancelUnpaidPastDeadline("B", 60);
    }

    private UnpaidOrderExpiryJob job(int minutes) {
        return new UnpaidOrderExpiryJob(orders, statuses, gateway, minutes);
    }
}
