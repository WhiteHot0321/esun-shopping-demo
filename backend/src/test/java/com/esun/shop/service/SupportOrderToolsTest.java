package com.esun.shop.service;

import com.esun.shop.dto.OrderPageResponse;
import com.esun.shop.dto.OrderView;
import com.esun.shop.exception.BusinessException;
import com.esun.shop.llm.ToolCall;
import com.esun.shop.llm.ToolSpec;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Unit tests for {@link SupportOrderTools}: argument handling and member binding (task 090 R2). */
@ExtendWith(MockitoExtension.class)
class SupportOrderToolsTest {
    private static final String ME = "me@example.com";

    @Mock
    private OrderStatusService orderStatusService;

    private final ObjectMapper mapper = JsonMapper.builder().build();
    private SupportOrderTools tools;

    @BeforeEach
    void setUp() {
        tools = new SupportOrderTools(orderStatusService, mapper);
    }

    @Test
    void specsDeclareNoMemberOrEmailParameter() {
        assertThat(tools.specs()).extracting(ToolSpec::name)
                .containsExactly(SupportOrderTools.GET_ORDER_STATUS, SupportOrderTools.LIST_MY_RECENT_ORDERS);
        for (ToolSpec spec : tools.specs()) {
            @SuppressWarnings("unchecked")
            Map<String, Object> properties = (Map<String, Object>) spec.parameters().get("properties");
            assertThat(properties.keySet()).allSatisfy(key -> assertThat(key)
                    .doesNotContainIgnoringCase("member").doesNotContainIgnoringCase("email"));
        }
    }

    @Test
    void getOrderStatus_alwaysUsesTheBoundMemberAndIgnoresModelSuppliedIdentity() throws Exception {
        Map<String, Object> args = new HashMap<>();
        args.put("order_id", " O1 ");
        args.put("member_id", "victim@example.com");
        args.put("email", "victim@example.com");
        when(orderStatusService.getMine("O1", ME)).thenReturn(order("O1"));

        Map<String, Object> result = mapper.readValue(tools.execute(new ToolCall("get_order_status", args), ME),
                new tools.jackson.core.type.TypeReference<Map<String, Object>>() { });

        verify(orderStatusService).getMine("O1", ME);
        assertThat(result.get("found")).isEqualTo(true);
        assertThat(result.get("status")).isEqualTo("已出貨");
        assertThat(result.get("payStatus")).isEqualTo("已付款");
        assertThat(result.get("paymentStatus")).isEqualTo("付款成功");
        // The receiver snapshot and the member id are not handed to the model.
        assertThat(result.keySet()).doesNotContain("memberId", "receiverName", "receiverPhone", "shippingAddress");
        assertThat(mapper.writeValueAsString(result)).doesNotContain("王小明", "0912", "台北市", ME);
    }

    /** The model repeats statuses verbatim, so an unlabelled one would show up in English in the chat (task 106). */
    @Test
    void everyStatusTheModelCanSeeHasAChineseLabel() throws Exception {
        List<String> names = java.util.stream.Stream.<Enum<?>[]>of(com.esun.shop.model.OrderStatus.values(),
                com.esun.shop.model.PayStatus.values(), com.esun.shop.model.PaymentStatus.values())
                .flatMap(java.util.Arrays::stream).map(Enum::name).toList();
        for (String name : names) {
            OrderView view = order("O1", name);
            when(orderStatusService.getMine("O1", ME)).thenReturn(view);
            when(orderStatusService.listMine(ME, null, null, 0, 5)).thenReturn(new OrderPageResponse(List.of(view), 1, 0, 5));
            assertThat(tools.execute(new ToolCall("get_order_status", Map.of("order_id", "O1")), ME)).doesNotContain(name);
            assertThat(tools.execute(new ToolCall("list_my_recent_orders", Map.of()), ME)).doesNotContain(name);
        }
    }

    @Test
    void foreignAndUnknownOrdersGiveTheSameNotFoundResult() {
        when(orderStatusService.getMine("FOREIGN", ME))
                .thenThrow(new BusinessException("找不到訂單", HttpStatus.NOT_FOUND));
        when(orderStatusService.getMine("MISSING", ME))
                .thenThrow(new BusinessException("找不到訂單", HttpStatus.NOT_FOUND));

        String foreign = tools.execute(new ToolCall("get_order_status", Map.of("order_id", "FOREIGN")), ME);
        String missing = tools.execute(new ToolCall("get_order_status", Map.of("order_id", "MISSING")), ME);

        assertThat(foreign).isEqualTo(missing).contains("\"found\":false");
    }

    @Test
    void otherOrderServiceErrorsAreNotDisguisedAsNotFound() {
        when(orderStatusService.getMine("O1", ME)).thenThrow(new BusinessException("x", HttpStatus.BAD_REQUEST));

        assertThatThrownBy(() -> tools.execute(new ToolCall("get_order_status", Map.of("order_id", "O1")), ME))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void missingNonStringOrOverlongOrderIdNeverReachesTheDatabase() {
        assertThat(tools.execute(new ToolCall("get_order_status", Map.of()), ME)).contains("\"found\":false");
        assertThat(tools.execute(new ToolCall("get_order_status", Map.of("order_id", 42)), ME)).contains("\"found\":false");
        assertThat(tools.execute(new ToolCall("get_order_status",
                Map.of("order_id", "x".repeat(SupportOrderTools.MAX_ORDER_ID_LENGTH + 1))), ME)).contains("\"found\":false");
        verifyNoInteractions(orderStatusService);
    }

    @Test
    void listRecent_usesTheBoundMemberAndClampsTheLimit() {
        when(orderStatusService.listMine(ME, null, null, 0, 5))
                .thenReturn(new OrderPageResponse(List.of(order("O1")), 1, 0, 5));

        String result = tools.execute(new ToolCall("list_my_recent_orders",
                Map.of("limit", 50, "member_id", "victim@example.com")), ME);

        verify(orderStatusService).listMine(ME, null, null, 0, 5);
        verify(orderStatusService, never()).listMine("victim@example.com", null, null, 0, 5);
        assertThat(result).contains("\"orderId\":\"O1\"").doesNotContain("receiver");
        // Each recent-order entry carries exactly the four allowed fields (no member id, no receiver data).
        List<Map<String, Object>> orders = mapper.readValue(result,
                new tools.jackson.core.type.TypeReference<Map<String, List<Map<String, Object>>>>() { }).get("orders");
        assertThat(orders).isNotEmpty().allSatisfy(order ->
                assertThat(order.keySet()).containsExactlyInAnyOrder("orderId", "createdAt", "status", "total"));
        assertThat(result).doesNotContain(ME);
    }

    @Test
    void clampLimit() {
        assertThat(SupportOrderTools.clampLimit(50)).isEqualTo(5);
        assertThat(SupportOrderTools.clampLimit(Long.MAX_VALUE)).isEqualTo(5);
        assertThat(SupportOrderTools.clampLimit(0)).isEqualTo(1);
        assertThat(SupportOrderTools.clampLimit(-3)).isEqualTo(1);
        assertThat(SupportOrderTools.clampLimit(3)).isEqualTo(3);
        assertThat(SupportOrderTools.clampLimit(2.9)).isEqualTo(2);
        assertThat(SupportOrderTools.clampLimit("4")).isEqualTo(4);
        assertThat(SupportOrderTools.clampLimit("abc")).isEqualTo(5);
        assertThat(SupportOrderTools.clampLimit(null)).isEqualTo(5);
    }

    @Test
    void unknownToolIsReportedWithoutTouchingOrders() {
        assertThat(tools.execute(new ToolCall("cancel_order", Map.of("order_id", "O1")), ME)).contains("error");
        verifyNoInteractions(orderStatusService);
    }

    @Test
    void refusesToRunWithoutAnAuthenticatedMember() {
        assertThatThrownBy(() -> tools.execute(new ToolCall("list_my_recent_orders", Map.of()), null))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> tools.execute(new ToolCall("list_my_recent_orders", Map.of()), " "))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(orderStatusService);
    }

    private static OrderView order(String id, String everyStatus) {
        LocalDateTime at = LocalDateTime.of(2026, 12, 1, 10, 0);
        return new OrderView(id, ME, everyStatus, BigDecimal.TEN, at, null, null, null, List.of(),
                List.of(new OrderView.TimelineEntry(null, everyStatus, "BUYER", at)),
                List.of(), everyStatus, everyStatus, false, null, BigDecimal.ZERO, false);
    }

    private static OrderView order(String id) {
        LocalDateTime at = LocalDateTime.of(2026, 12, 1, 10, 0);
        return new OrderView(id, ME, "SHIPPED", new BigDecimal("300"), at, "王小明", "0912-345-678", "台北市測試路 1 號",
                List.of(new OrderView.Item("P1", "防水登山鞋", 1, new BigDecimal("300"), new BigDecimal("300"))),
                List.of(new OrderView.TimelineEntry(null, "CREATED", "BUYER", at)),
                List.of(), "PAID", "SUCCEEDED", false, null, BigDecimal.ZERO, false);
    }
}
