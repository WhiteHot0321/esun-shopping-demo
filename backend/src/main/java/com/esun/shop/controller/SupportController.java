package com.esun.shop.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.esun.shop.dto.ApiResponse;
import com.esun.shop.dto.AskQuestionRequest;
import com.esun.shop.dto.SupportAnswer;
import com.esun.shop.dto.SupportStatus;
import com.esun.shop.service.SupportService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "客服 Support", description = "商品問答（RAG）")
@RestController
@RequestMapping("/api/support")
public class SupportController {
    private final SupportService supportService;

    public SupportController(SupportService supportService) {
        this.supportService = supportService;
    }

    /** Configuration only, never a probe of the model: a temporary outage must not make the entry point disappear. */
    @Operation(summary = "是否提供 AI 客服（公開）")
    @GetMapping("/status")
    public ApiResponse<SupportStatus> status() {
        return ApiResponse.ok(new SupportStatus(supportService.isEnabled()));
    }

    /**
     * Public route with optional authentication (task 090 R2): {@code JwtAuthFilter} sets {@code authenticatedEmail}
     * only after validating a Bearer token exactly as on protected routes, and answers 401 for an invalid one. That
     * attribute, never the request body, decides whose orders the assistant may look up.
     */
    @Operation(summary = "客服問答（公開；附有效登入憑證時可查詢本人訂單）")
    @PostMapping("/ask")
    public ApiResponse<SupportAnswer> ask(@Valid @RequestBody AskQuestionRequest request, HttpServletRequest httpRequest) {
        Object identity = httpRequest.getAttribute("authenticatedEmail");
        String memberId = identity instanceof String email && !email.isBlank() ? email : null;
        return ApiResponse.ok(supportService.answer(request.getQuestion().trim(), memberId));
    }
}
