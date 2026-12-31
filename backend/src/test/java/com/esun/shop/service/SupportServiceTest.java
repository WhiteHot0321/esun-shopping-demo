package com.esun.shop.service;

import com.esun.shop.dto.SourceInfo;
import com.esun.shop.dto.SupportAnswer;
import com.esun.shop.exception.BusinessException;
import com.esun.shop.llm.ChatMessage;
import com.esun.shop.llm.ChatResult;
import com.esun.shop.llm.LlmClient;
import com.esun.shop.llm.OllamaUnavailableException;
import com.esun.shop.llm.PolicyCorpus;
import com.esun.shop.llm.RetrievalService;
import com.esun.shop.llm.SearchResult;
import com.esun.shop.llm.ToolCall;
import com.esun.shop.llm.ToolSpec;
import com.esun.shop.model.Product;
import com.esun.shop.repository.FaqRepository;
import com.esun.shop.repository.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link SupportService}. RetrievalService/LlmClient/repositories are mocked
 * so these exercise only the service's own logic (context assembly, source lookup, and mapping
 * a failed Ollama call to a 503 BusinessException), not the real RAG pipeline.
 */
@ExtendWith(MockitoExtension.class)
class SupportServiceTest {

    @Mock
    private RetrievalService retrievalService;

    @Mock
    private LlmClient llmClient;

    @Mock
    private ProductRepository productRepository;

    @Mock
    private FaqRepository faqRepository;

    @Mock
    private SupportOrderTools orderTools;

    private SupportService supportService;

    @BeforeEach
    void setUp() {
        // The real bundled policy documents: they are part of the build and give policy sources their titles.
        supportService = new SupportService(retrievalService, llmClient, productRepository, faqRepository,
                new PolicyCorpus(), orderTools, 4, 2);
    }

    @Test
    void answer_returnsLlmAnswerWithMatchedSources() {
        SearchResult productMatch = new SearchResult("product", "P001", "防水登山鞋", 0.91);
        when(retrievalService.search("有防水的商品嗎？", 4)).thenReturn(List.of(productMatch));
        when(productRepository.findByIds(List.of("P001"))).thenReturn(List.of(product("P001", "防水登山鞋", "2500", 3)));
        when(llmClient.chat(anyString(), anyString())).thenReturn("有的，防水登山鞋現在有現貨。");

        SupportAnswer result = supportService.answer("有防水的商品嗎？");

        assertThat(result.getAnswer()).isEqualTo("有的，防水登山鞋現在有現貨。");
        assertThat(result.getSources()).hasSize(1);
        assertThat(result.getSources().get(0).getTitle()).isEqualTo("防水登山鞋");
        assertThat(result.getSources().get(0).getSimilarity()).isEqualTo(0.91);
    }

    // ---- task 110: price and stock come from the database, not from the indexed text ----

    @Test
    void anonymousPromptUsesTheCurrentPriceAndStockInsteadOfTheIndexedText() {
        when(retrievalService.search("馬克杯還有貨嗎？", 4)).thenReturn(List.of(
                new SearchResult("product", "S003", "商品名稱：限量馬克杯；價格：NT$600.00；庫存：1 件", 0.9)));
        when(productRepository.findByIds(List.of("S003")))
                .thenReturn(List.of(product("S003", "限量馬克杯", "550.00", 0)));
        when(llmClient.chat(anyString(), anyString())).thenReturn("a");

        supportService.answer("馬克杯還有貨嗎？");

        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(llmClient).chat(prompt.capture(), eq("馬克杯還有貨嗎？"));
        assertThat(prompt.getValue()).contains("- 商品名稱：限量馬克杯；價格：NT$550.00；庫存：0 件")
                .doesNotContain("庫存：1 件", "NT$600.00");
    }

    @Test
    void memberPromptUsesTheCurrentPriceAndStockInsteadOfTheIndexedText() {
        when(retrievalService.search("馬克杯還有貨嗎？", 4)).thenReturn(List.of(
                new SearchResult("product", "S003", "商品名稱：限量馬克杯；價格：NT$600.00；庫存：1 件", 0.9)));
        when(productRepository.findByIds(List.of("S003")))
                .thenReturn(List.of(product("S003", "限量馬克杯", "550.00", 0)));
        when(orderTools.specs()).thenReturn(SPECS);
        when(llmClient.chatWithTools(any(), any())).thenReturn(new ChatResult("a", List.of()));

        supportService.answer("馬克杯還有貨嗎？", "me@example.com");

        ArgumentCaptor<List<ChatMessage>> messages = messagesCaptor();
        verify(llmClient).chatWithTools(messages.capture(), eq(SPECS));
        assertThat(messages.getValue().get(0).content())
                .contains("- 商品名稱：限量馬克杯；價格：NT$550.00；庫存：0 件")
                .doesNotContain("庫存：1 件", "NT$600.00");
    }

    @Test
    void delistedProductIsLeftOutOfThePromptAndTheSources() {
        when(retrievalService.search(anyString(), anyInt())).thenReturn(List.of(
                new SearchResult("product", "GONE", "商品名稱：已下架的杯子；價格：NT$600.00；庫存：5 件", 0.9),
                new SearchResult("policy", "removed-9", "政策內容", 0.8),
                new SearchResult("product", "P001", "商品名稱：防水登山鞋；價格：NT$2500；庫存：9 件", 0.7)));
        // Like the real query, only products that are still listed come back.
        when(productRepository.findByIds(List.of("GONE", "P001")))
                .thenReturn(List.of(product("P001", "防水登山鞋", "2500", 3)));
        when(llmClient.chat(anyString(), anyString())).thenReturn("a");

        SupportAnswer result = supportService.answer("杯子還有嗎？");

        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(llmClient).chat(prompt.capture(), anyString());
        assertThat(prompt.getValue()).doesNotContain("已下架的杯子")
                .contains("- 政策內容\n- 商品名稱：防水登山鞋；價格：NT$2500；庫存：3 件");
        assertThat(result.getSources()).extracting(SourceInfo::getSourceId).containsExactly("removed-9", "P001");
    }

    @Test
    void onlyDelistedProductsFound_promptSaysNothingWasFound() {
        when(retrievalService.search(anyString(), anyInt())).thenReturn(List.of(
                new SearchResult("product", "GONE", "商品名稱：已下架的杯子；價格：NT$600.00；庫存：5 件", 0.9)));
        when(productRepository.findByIds(List.of("GONE"))).thenReturn(List.of());
        when(llmClient.chat(anyString(), anyString())).thenReturn("a");

        assertThat(supportService.answer("杯子還有嗎？").getSources()).isEmpty();

        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(llmClient).chat(prompt.capture(), anyString());
        assertThat(prompt.getValue()).contains("（沒有找到相關資料）").doesNotContain("已下架的杯子");
    }

    @Test
    void answer_titlesPolicySourcesAndPutsPolicyTextIntoThePrompt() {
        SearchResult policyMatch = new SearchResult("policy", "returns-3", "退換貨政策（範例）｜退款時間\n約 5-7 個工作天", 0.032);
        SearchResult unknownPolicy = new SearchResult("policy", "removed-9", "已移除的段落", 0.016);
        when(retrievalService.search("退款要多久？", 4)).thenReturn(List.of(policyMatch, unknownPolicy));
        when(llmClient.chat(anyString(), eq("退款要多久？"))).thenReturn("約 5-7 個工作天。");

        SupportAnswer result = supportService.answer("退款要多久？");

        assertThat(result.getSources()).extracting(SourceInfo::getTitle)
                .containsExactly("退換貨政策（範例）／退款時間", "removed-9");
        assertThat(result.getSources().get(0).getSourceType()).isEqualTo("policy");
        assertThat(result.getSources().get(0).getSimilarity()).isEqualTo(0.032);
        ArgumentCaptor<String> systemPrompt = ArgumentCaptor.forClass(String.class);
        verify(llmClient).chat(systemPrompt.capture(), eq("退款要多久？"));
        assertThat(systemPrompt.getValue()).contains("- 退換貨政策（範例）｜退款時間\n約 5-7 個工作天", "購物政策");
    }

    @Test
    void answer_doesNotHtmlEscapeTheLlmAnswer() {
        when(retrievalService.search(anyString(), anyInt())).thenReturn(List.of());
        when(llmClient.chat(anyString(), anyString())).thenReturn("H&M <script> 品牌 \"優惠\"");

        SupportAnswer result = supportService.answer("有 H&M 嗎？");

        // SupportChat.vue renders this through {{ }} text interpolation, which already
        // escapes on output; escaping here too would double-encode & and " for the user.
        assertThat(result.getAnswer()).isEqualTo("H&M <script> 品牌 \"優惠\"");
    }

    @Test
    void answer_whenOllamaUnavailable_throws503BusinessException() {
        when(retrievalService.search(anyString(), anyInt())).thenReturn(List.of());
        when(llmClient.chat(anyString(), anyString()))
                .thenThrow(new OllamaUnavailableException("Ollama 服務無法連線", new RuntimeException("connection refused")));

        assertThatThrownBy(() -> supportService.answer("問題"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getStatus())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    // ---- task 090 R2: order tools ----

    private static final List<ToolSpec> SPECS = List.of(new ToolSpec("get_order_status", "d", Map.of()));

    @Test
    void anonymousAnswer_usesPlainChatWithLoginHintAndNeverOffersTools() {
        when(retrievalService.search(anyString(), anyInt())).thenReturn(List.of());
        when(llmClient.chat(anyString(), anyString())).thenReturn("請先登入");

        assertThat(supportService.answer("我的訂單到哪了？", null).getAnswer()).isEqualTo("請先登入");

        ArgumentCaptor<String> systemPrompt = ArgumentCaptor.forClass(String.class);
        verify(llmClient).chat(systemPrompt.capture(), eq("我的訂單到哪了？"));
        assertThat(systemPrompt.getValue()).contains(SupportService.ANONYMOUS_ORDER_NOTE.strip())
                .doesNotContain("get_order_status");
        verify(llmClient, never()).chatWithTools(any(), any());
        verifyNoInteractions(orderTools);
    }

    @Test
    void memberAnswer_runsToolCallsForTheBoundMemberAndPassesResultsBackAsToolMessages() {
        when(retrievalService.search(anyString(), anyInt())).thenReturn(List.of());
        when(orderTools.specs()).thenReturn(SPECS);
        ToolCall call = new ToolCall("get_order_status", Map.of("order_id", "O1", "member_id", "other@example.com"));
        when(llmClient.chatWithTools(any(), any()))
                .thenReturn(new ChatResult("", List.of(call)))
                .thenReturn(new ChatResult("訂單 O1 已出貨", List.of()));
        when(orderTools.execute(call, "me@example.com")).thenReturn("{\"found\":true}");

        assertThat(supportService.answer("O1 到哪了", "me@example.com").getAnswer()).isEqualTo("訂單 O1 已出貨");

        verify(orderTools).execute(call, "me@example.com");
        verify(llmClient, never()).chat(anyString(), anyString());
        ArgumentCaptor<List<ChatMessage>> messages = messagesCaptor();
        verify(llmClient, times(2)).chatWithTools(messages.capture(), eq(SPECS));
        List<ChatMessage> second = messages.getAllValues().get(1);
        assertThat(second).extracting(ChatMessage::role).containsExactly("system", "user", "assistant", "tool");
        assertThat(second.get(0).content()).contains(SupportService.MEMBER_ORDER_NOTE.strip());
        assertThat(second.get(3).content()).isEqualTo("{\"found\":true}");
        assertThat(second.get(3).toolName()).isEqualTo("get_order_status");
    }

    @Test
    void memberAnswer_capsToolRoundsAndAsksOnceMoreWithoutTools() {
        when(retrievalService.search(anyString(), anyInt())).thenReturn(List.of());
        when(orderTools.specs()).thenReturn(SPECS);
        ToolCall call = new ToolCall("list_my_recent_orders", Map.of());
        // The model never stops asking for tools.
        when(llmClient.chatWithTools(any(), any())).thenReturn(new ChatResult("", List.of(call)));
        when(orderTools.execute(any(), any())).thenReturn("{}");

        assertThat(supportService.answer("我的訂單", "me@example.com").getAnswer())
                .isEqualTo(SupportService.TOOL_LIMIT_FALLBACK);

        verify(orderTools, times(2)).execute(call, "me@example.com");
        ArgumentCaptor<List<ToolSpec>> tools = toolsCaptor();
        verify(llmClient, times(3)).chatWithTools(any(), tools.capture());
        assertThat(tools.getAllValues()).containsExactly(SPECS, SPECS, List.of());
    }

    @Test
    void memberAnswer_runsAtMostThreeToolCallsPerRound() {
        when(retrievalService.search(anyString(), anyInt())).thenReturn(List.of());
        when(orderTools.specs()).thenReturn(SPECS);
        List<ToolCall> five = java.util.stream.IntStream.range(0, 5)
                .mapToObj(i -> new ToolCall("get_order_status", Map.of("order_id", "O" + i))).toList();
        when(llmClient.chatWithTools(any(), any()))
                .thenReturn(new ChatResult("", five))
                .thenReturn(new ChatResult("done", List.of()));
        for (int i = 0; i < 5; i++) {
            // Calls 3 and 4 must never run; lenient so their (distinct) stubs are allowed to stay unused.
            (i < 3 ? when(orderTools.execute(five.get(i), "me@example.com"))
                    : org.mockito.Mockito.lenient().when(orderTools.execute(five.get(i), "me@example.com")))
                    .thenReturn("{\"r\":" + i + "}");
        }

        assertThat(supportService.answer("q", "me@example.com").getAnswer()).isEqualTo("done");

        // Exactly calls 0..2 run, in order; calls 3 and 4 never run.
        org.mockito.InOrder order = org.mockito.Mockito.inOrder(orderTools);
        for (int i = 0; i < 3; i++) {
            order.verify(orderTools).execute(five.get(i), "me@example.com");
        }
        verify(orderTools, times(3)).execute(any(), any());
        ArgumentCaptor<List<ChatMessage>> messages = messagesCaptor();
        verify(llmClient, times(2)).chatWithTools(messages.capture(), any());
        List<ChatMessage> second = messages.getAllValues().get(1);
        // Only the executed calls are replayed, each paired with its own result; calls 3 and 4 are dropped entirely.
        assertThat(second).extracting(ChatMessage::role).containsExactly("system", "user", "assistant", "tool", "tool", "tool");
        assertThat(second.get(2).toolCalls()).containsExactlyElementsOf(five.subList(0, 3));
        assertThat(second).filteredOn(m -> m.role().equals("tool")).extracting(ChatMessage::content)
                .containsExactly("{\"r\":0}", "{\"r\":1}", "{\"r\":2}");
    }

    @Test
    void promptsGiveEachCallerOneConsistentGroundingRule() {
        when(retrievalService.search(anyString(), anyInt())).thenReturn(List.of());
        when(llmClient.chat(anyString(), anyString())).thenReturn("a");
        when(orderTools.specs()).thenReturn(SPECS);
        when(llmClient.chatWithTools(any(), any())).thenReturn(new ChatResult("m", List.of()));

        supportService.answer("q", null);
        supportService.answer("q", "me@example.com");

        ArgumentCaptor<String> anonymous = ArgumentCaptor.forClass(String.class);
        verify(llmClient).chat(anonymous.capture(), eq("q"));
        ArgumentCaptor<List<ChatMessage>> messages = messagesCaptor();
        verify(llmClient).chatWithTools(messages.capture(), eq(SPECS));
        String member = messages.getValue().get(0).content();

        // Anonymous: references only and no tools, so order questions need a login; the staff channel that the
        // shipping policy offers may be relayed (owner decision 2026-12-06), but no contact detail beyond the data.
        assertThat(anonymous.getValue())
                .contains("必須是參考資料中原本就有的", "你無法查詢任何訂單", "請他先登入會員後再詢問",
                        "提供訂單編號給客服查詢", "照資料原本的說法告知", "不要提到資料中沒有的聯絡方式")
                .doesNotContain("工具回傳結果", "get_order_status", "list_my_recent_orders", "不要提供其他查詢管道",
                        "不要請他把訂單編號提供給客服人員");
        // Member: tool results are a valid source, and the references-only rule is not stated as well.
        assertThat(member).contains("參考資料與工具回傳結果", "參考資料或工具回傳結果中")
                .doesNotContain("必須是參考資料中原本就有的");
        // Both: amounts are NT$ and no made-up sections. The rule names no concrete examples: the live run on
        // 2026-12-08 showed qwen3:8b repeating the prompt's own example words (禮品區／禮品包) in 7 of 7 gift answers.
        assertThat(List.of(anonymous.getValue(), member)).allSatisfy(prompt ->
                assertThat(prompt).contains("新台幣（NT$）", "不要提到資料中沒有的商品分類、專區、活動或服務",
                                "不要自行判斷本店有沒有提供", "絕對不要請使用者在對話中提供卡號、密碼或任何付款資料",
                                "即使資料中沒有答案，也一定要請他瀏覽商品列表")
                        .doesNotContain("禮品區", "禮品包"));
        // Member only: tool results invited advice the data does not give ("pay soon or the order is cancelled",
        // 2026-12-08 live run). The anonymous prompt keeps its one legitimate next step, asking for a login.
        assertThat(member).contains("使用者沒有問時，不要補充後果、期限");
        assertThat(anonymous.getValue()).doesNotContain("使用者沒有問時，不要補充後果、期限");
    }

    @Test
    void toolRoundLimitAboveTheDesignCapIsRejected() {
        assertThatThrownBy(() -> new SupportService(retrievalService, llmClient, productRepository, faqRepository,
                new PolicyCorpus(), orderTools, 4, 3)).isInstanceOf(IllegalArgumentException.class);
    }

    private static Product product(String id, String name, String price, int quantity) {
        Product product = new Product();
        product.setProductId(id);
        product.setProductName(name);
        product.setPrice(new BigDecimal(price));
        product.setQuantity(quantity);
        return product;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ArgumentCaptor<List<ChatMessage>> messagesCaptor() {
        return (ArgumentCaptor) ArgumentCaptor.forClass(List.class);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ArgumentCaptor<List<ToolSpec>> toolsCaptor() {
        return (ArgumentCaptor) ArgumentCaptor.forClass(List.class);
    }
}
