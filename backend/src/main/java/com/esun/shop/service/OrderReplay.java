package com.esun.shop.service;

import com.esun.shop.dto.OrderItemRequest;
import com.esun.shop.exception.BusinessException;
import com.esun.shop.repository.OrderRepository;
import com.esun.shop.repository.OrderRepository.OrderContent;
import org.springframework.http.HttpStatus;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * A reused {@code requestId} returns the original order only for the same request (task 107). Otherwise the caller would
 * get a success for an order that does not contain what was just asked for. The stored order is what is compared, so no
 * request fingerprint has to be kept.
 */
final class OrderReplay {
    static final String CONTENT_MISMATCH = "這個 requestId 已用於內容不同的訂單，請確認「我的訂單」後再重新送出";

    private OrderReplay() {
    }

    /**
     * @param shippingAddressId null means "my default address", which may have changed since, so it is not compared
     * @param items             null when the request does not name them (cart checkout: the cart is empty after the
     *                          first success, so a genuine retry has nothing to compare)
     */
    static void requireSameContent(OrderRepository orders, String orderId, Long shippingAddressId, String couponCode,
                                   List<OrderItemRequest> items) {
        OrderContent original = orders.findContent(orderId).orElse(null);
        if (original == null) return;
        boolean sameAddress = shippingAddressId == null || shippingAddressId.equals(original.shippingAddressId());
        boolean sameCoupon = Objects.equals(normalizeCoupon(couponCode), original.couponCode());
        boolean sameItems = items == null || quantities(items).equals(original.quantities());
        if (!sameAddress || !sameCoupon || !sameItems) {
            throw new BusinessException(CONTENT_MISMATCH, HttpStatus.CONFLICT);
        }
    }

    private static Map<String, Integer> quantities(List<OrderItemRequest> items) {
        Map<String, Integer> quantities = new HashMap<>();
        items.forEach(item -> quantities.merge(item.getProductId(), item.getQuantity(), Integer::sum));
        return quantities;
    }

    /** Same normalisation as {@link CouponService}, which stores the upper-case code. */
    private static String normalizeCoupon(String code) {
        return code == null || code.isBlank() ? null : code.trim().toUpperCase(Locale.ROOT);
    }
}
