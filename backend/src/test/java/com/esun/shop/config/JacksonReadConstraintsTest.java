package com.esun.shop.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.esun.shop.controller.OrderController;
import com.esun.shop.security.ActiveMemberTestConfig;
import com.esun.shop.security.JwtService;
import com.esun.shop.service.OrderService;
import com.esun.shop.service.OrderStatusService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.http.converter.AbstractJacksonHttpMessageConverter;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Task 088 (Codex 088-JSON-02): Jackson 3 defaults {@code maxStringLength} to 100,000,000 chars versus 20,000,000 in
 * Jackson 2. {@code application.yml} pins the old ceiling; this asserts it reaches the mapper that actually reads
 * {@code @RequestBody} JSON, not only the {@link JsonMapper} bean, so a converter built some other way would fail here.
 *
 * <p>Same slice and mocks as {@code OrderControllerValidationTest}, so both share one cached context.
 */
@WebMvcTest(OrderController.class)
@Import(ActiveMemberTestConfig.class)
@AutoConfigureMockMvc(addFilters = false)
class JacksonReadConstraintsTest {

    private static final int JACKSON_2_MAX_STRING_LENGTH = 20_000_000;

    @Autowired
    private RequestMappingHandlerAdapter handlerAdapter;

    @Autowired
    private JsonMapper jsonMapper;

    @MockitoBean
    private OrderService orderService;

    @MockitoBean
    private OrderStatusService orderStatusService;

    @MockitoBean
    private JwtService jwtService;

    // Only converters that read application/json. springdoc also puts jackson-dataformat-yaml on the classpath, so MVC
    // registers a YAML converter whose mapper is not built from spring.jackson.* (its maxStringLength stays 100M), but
    // snakeyaml-engine rejects any YAML document over 3 MiB code points before that limit can matter.
    @Test
    void requestBodyMapperKeepsJackson2MaxStringLength() {
        List<AbstractJacksonHttpMessageConverter<?>> jsonConverters = handlerAdapter.getMessageConverters().stream()
                .filter(AbstractJacksonHttpMessageConverter.class::isInstance)
                .<AbstractJacksonHttpMessageConverter<?>>map(c -> (AbstractJacksonHttpMessageConverter<?>) c)
                .filter(c -> c.canRead(Map.class, MediaType.APPLICATION_JSON))
                .toList();

        assertThat(jsonConverters).isNotEmpty();
        assertThat(jsonConverters).allSatisfy(converter -> assertThat(converter.getMapper().tokenStreamFactory()
                .streamReadConstraints().getMaxStringLength()).isEqualTo(JACKSON_2_MAX_STRING_LENGTH));
        assertThat(jsonMapper.tokenStreamFactory().streamReadConstraints().getMaxStringLength())
                .isEqualTo(JACKSON_2_MAX_STRING_LENGTH);
    }
}
