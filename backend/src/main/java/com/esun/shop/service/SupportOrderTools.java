package com.esun.shop.service;

import com.esun.shop.dto.OrderPageResponse;
import com.esun.shop.dto.OrderView;
import com.esun.shop.exception.BusinessException;
import com.esun.shop.llm.ToolCall;
import com.esun.shop.llm.ToolSpec;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only order tools the support assistant may offer to the model (task 090 R2, authorization-critical).
 *
 * <ul>
 *   <li>The member is always the {@code memberId} the caller passes in, which {@link SupportService} takes from the
 *       verified JWT. No tool declares a member id or email parameter, and {@link #execute} reads only the arguments
 *       listed below; anything else the model sends (e.g. {@code member_id}, {@code email}) is ignored.</li>
 *   <li>Ownership is enforced by {@link OrderStatusService#getMine}/{@link OrderStatusService#listMine}, the same
 *       methods behind {@code GET /api/orders/**}; there is no tool-specific SQL.</li>
 *   <li>A foreign order and an order that does not exist produce the identical {@link #NOT_FOUND} result, so the
 *       tool cannot be used to probe which order ids exist.</li>
 *   <li>Nothing here changes state: no cancel, pay or update.</li>
 *   <li>Results carry only what the spec lists (status, payment, items, totals, timeline / id, time, status, total);
 *       the receiver's name, phone and address and the member id are left out of what the model sees.</li>
 * </ul>
 */
@Component
public class SupportOrderTools {
    public static final String GET_ORDER_STATUS = "get_order_status";
    public static final String LIST_MY_RECENT_ORDERS = "list_my_recent_orders";
    public static final int MAX_RECENT_ORDERS = 5;
    /** Longer than any id the order service issues; longer input is rejected without a database lookup. */
    static final int MAX_ORDER_ID_LENGTH = 64;

    static final Map<String, Object> NOT_FOUND = Map.of("found", false, "message", "找不到此訂單");

    private static final List<ToolSpec> SPECS = List.of(
            new ToolSpec(GET_ORDER_STATUS,
                    "查詢目前登入會員自己的一筆訂單：訂單狀態、付款狀態、商品明細、金額與狀態歷程。只能查詢本人的訂單。",
                    Map.of("type", "object",
                            "properties", Map.of("order_id", Map.of("type", "string", "description", "訂單編號")),
                            "required", List.of("order_id"))),
            new ToolSpec(LIST_MY_RECENT_ORDERS,
                    "列出目前登入會員自己最近的訂單（最多 " + MAX_RECENT_ORDERS + " 筆）：訂單編號、建立時間、狀態與總金額。",
                    Map.of("type", "object",
                            "properties", Map.of("limit", Map.of("type", "integer",
                                    "description", "筆數，1 到 " + MAX_RECENT_ORDERS + "，預設 " + MAX_RECENT_ORDERS)),
                            "required", List.of())));

    /**
     * What the buyer sees in 「我的訂單」 (OrdersPanel.vue). The model repeats status values verbatim, so it is given
     * these instead of the enum names. The three enums share no name with a different meaning except PayStatus.SHIPPED,
     * a legacy value nothing sets.
     */
    private static final Map<String, String> LABELS = Map.ofEntries(
            Map.entry("CREATED", "待確認"), Map.entry("CONFIRMED", "已確認"), Map.entry("SHIPPED", "已出貨"),
            Map.entry("DELIVERED", "已送達"), Map.entry("CANCELLED", "已取消"),
            Map.entry("PENDING", "未付款"), Map.entry("PAID", "已付款"),
            Map.entry("INITIATED", "付款處理中"), Map.entry("SUCCEEDED", "付款成功"),
            Map.entry("FAILED", "付款失敗"), Map.entry("REFUND_REQUIRED", "待退款"));

    private final OrderStatusService orderStatusService;
    private final ObjectMapper objectMapper;

    public SupportOrderTools(OrderStatusService orderStatusService, ObjectMapper objectMapper) {
        this.orderStatusService = orderStatusService;
        this.objectMapper = objectMapper;
    }

    public List<ToolSpec> specs() {
        return SPECS;
    }

    /**
     * Runs one tool call for {@code memberId} and returns its result as JSON text for the model.
     *
     * @param memberId the authenticated member (JWT subject); never taken from the model
     */
    public String execute(ToolCall call, String memberId) {
        if (memberId == null || memberId.isBlank()) {
            // SupportService never offers tools without an authenticated member; refuse rather than guess.
            throw new IllegalStateException("order tools require an authenticated member");
        }
        Map<String, Object> result = switch (call.name()) {
            case GET_ORDER_STATUS -> getOrderStatus(call.arguments().get("order_id"), memberId);
            case LIST_MY_RECENT_ORDERS -> listRecent(call.arguments().get("limit"), memberId);
            default -> Map.of("error", "未知的工具：" + call.name());
        };
        try {
            return objectMapper.writeValueAsString(result);
        } catch (JacksonException ex) {
            throw new IllegalStateException("tool result is not serializable", ex);
        }
    }

    private Map<String, Object> getOrderStatus(Object rawOrderId, String memberId) {
        if (!(rawOrderId instanceof String orderId) || orderId.isBlank()) {
            return Map.of("found", false, "message", "請提供訂單編號");
        }
        orderId = orderId.trim();
        if (orderId.length() > MAX_ORDER_ID_LENGTH) {
            return NOT_FOUND;
        }
        OrderView view;
        try {
            view = orderStatusService.getMine(orderId, memberId);
        } catch (BusinessException ex) {
            if (ex.getStatus() == HttpStatus.NOT_FOUND) {
                return NOT_FOUND;
            }
            throw ex;
        }
        Map<String, Object> order = new LinkedHashMap<>();
        order.put("found", true);
        order.put("orderId", view.orderId());
        order.put("status", label(view.status()));
        order.put("payStatus", label(view.payStatus()));
        order.put("paymentStatus", label(view.paymentStatus()));
        order.put("total", view.price());
        order.put("discountAmount", view.discountAmount());
        order.put("couponCode", view.couponCode());
        order.put("createdAt", String.valueOf(view.createdAt()));
        order.put("items", view.items().stream().map(item -> fields(
                "productName", item.productName() == null ? item.productId() : item.productName(),
                "quantity", item.quantity(),
                "unitPrice", item.unitPrice(),
                "subtotal", item.itemPrice())).toList());
        order.put("timeline", view.timeline().stream().map(entry -> fields(
                "status", label(entry.toStatus()),
                "at", String.valueOf(entry.createdAt()))).toList());
        return order;
    }

    private Map<String, Object> listRecent(Object rawLimit, String memberId) {
        int limit = clampLimit(rawLimit);
        OrderPageResponse page = orderStatusService.listMine(memberId, null, null, 0, limit);
        return Map.of("orders", page.orders().stream().map(view -> fields(
                "orderId", view.orderId(),
                "createdAt", String.valueOf(view.createdAt()),
                "status", label(view.status()),
                "total", view.price())).toList());
    }

    private static String label(String status) {
        return status == null ? null : LABELS.getOrDefault(status, status);
    }

    /** Insertion-ordered map that, unlike {@code Map.of}, accepts null values (e.g. an order without payment). */
    private static Map<String, Object> fields(Object... keysAndValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            map.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return map;
    }

    /** Model-supplied limit: numbers or numeric strings, clamped to 1..5; anything else means 5. */
    static int clampLimit(Object rawLimit) {
        long requested;
        if (rawLimit instanceof Number number) {
            requested = number.longValue();
        } else if (rawLimit instanceof String text) {
            try {
                requested = Long.parseLong(text.trim());
            } catch (NumberFormatException ex) {
                requested = MAX_RECENT_ORDERS;
            }
        } else {
            requested = MAX_RECENT_ORDERS;
        }
        return (int) Math.max(1, Math.min(MAX_RECENT_ORDERS, requested));
    }
}
