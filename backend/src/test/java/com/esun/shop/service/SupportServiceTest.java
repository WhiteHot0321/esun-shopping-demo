package com.esun.shop.service;

import com.esun.shop.dto.SourceInfo;
import com.esun.shop.dto.SupportAnswer;
import com.esun.shop.exception.BusinessException;
import com.esun.shop.llm.LlmClient;
import com.esun.shop.llm.OllamaUnavailableException;
import com.esun.shop.llm.PolicyCorpus;
import com.esun.shop.llm.RetrievalService;
import com.esun.shop.llm.SearchResult;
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

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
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

    private SupportService supportService;

    @BeforeEach
    void setUp() {
        // The real bundled policy documents: they are part of the build and give policy sources their titles.
        supportService = new SupportService(retrievalService, llmClient, productRepository, faqRepository,
                new PolicyCorpus(), 4);
    }

    @Test
    void answer_returnsLlmAnswerWithMatchedSources() {
        SearchResult productMatch = new SearchResult("product", "P001", "防水登山鞋", 0.91);
        when(retrievalService.search("有防水的商品嗎？", 4)).thenReturn(List.of(productMatch));
        Product product = new Product();
        product.setProductName("防水登山鞋");
        when(productRepository.findById("P001")).thenReturn(product);
        when(llmClient.chat(anyString(), anyString())).thenReturn("有的，防水登山鞋現在有現貨。");

        SupportAnswer result = supportService.answer("有防水的商品嗎？");

        assertThat(result.getAnswer()).isEqualTo("有的，防水登山鞋現在有現貨。");
        assertThat(result.getSources()).hasSize(1);
        assertThat(result.getSources().get(0).getTitle()).isEqualTo("防水登山鞋");
        assertThat(result.getSources().get(0).getSimilarity()).isEqualTo(0.91);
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
}
