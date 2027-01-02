package com.esun.shop.security;

import com.esun.shop.dto.ApiResponse;
import com.esun.shop.model.Member;
import com.esun.shop.repository.MemberRepository;
import tools.jackson.databind.ObjectMapper;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Guards {@code /api/**}: a valid {@code Authorization: Bearer <token>} header is required
 * except for the public routes listed in {@link #isPublic}. A plain {@code Filter}
 * (via {@link OncePerRequestFilter}, already on the classpath through spring-boot-starter-web -
 * no Spring Security dependency needed) rather than a {@code HandlerInterceptor} because it
 * needs to reject unauthenticated requests before Spring MVC does any argument resolution or
 * validation work, and to write the 401 body itself (interceptors run after the exception-handling
 * machinery is already wired up but still inside MVC's dispatch, filters run in front of it).
 *
 * Endpoint protection decision (see PR description for the full writeup):
 *  - Public: POST /api/auth/register, POST /api/auth/login, POST /api/auth/forgot-password,
 *    POST /api/auth/reset-password, POST /api/payments/callback and /api/payments/ecpay/callback (payment-provider
 *    webhooks: authenticated by their signature/CheckMacValue instead of a JWT), GET /api/products/available, GET /api/products/{id}/recommendations (aggregate-only), POST /api/support/ask, GET /api/support/status,
 *    GET /uploads/products/{uuid}.{jpg|png|webp} (product images shown in the public catalog),
 *    GET /v3/api-docs and /swagger-ui (API documentation, removable with API_DOCS_ENABLED=false)
 *    (POST /api/support/ask is public with optional authentication: when an Authorization header is present it is
 *    validated exactly like a protected route's and an invalid one is 401; see {@code isOptionalAuthRoute})
 *    (a shopper must be able to browse, ask product questions, log in, and recover a
 *    forgotten password before they have a token).
 *  - Protected: POST /api/products, POST /api/orders, POST /api/auth/change-password
 *    (state-changing actions that require knowing who the caller is).
 */
@Component
public class JwtAuthFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(JwtAuthFilter.class);
    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;
    private final ObjectMapper objectMapper;
    private final MemberRepository memberRepository;

    public JwtAuthFilter(JwtService jwtService, ObjectMapper objectMapper, MemberRepository memberRepository) {
        this.memberRepository = memberRepository;
        this.jwtService = jwtService;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (isPublic(request)) {
            if (isOptionalAuthRoute(request) && request.getHeader("Authorization") != null) {
                // Task 090 R2: the support assistant is public, but a caller that does present credentials must
                // present valid ones - they decide whose orders the assistant may read. Same checks as protected
                // routes; an invalid token is 401 (not a silent downgrade to anonymous) so the frontend logs out.
                if (!authenticate(request, response)) {
                    return;
                }
            }
            filterChain.doFilter(request, response);
            return;
        }

        if (!authenticate(request, response)) {
            return;
        }
        filterChain.doFilter(request, response);
    }

    /**
     * Validates the Bearer token and, on success, sets {@code authenticatedEmail}/{@code authenticatedRole}.
     * On failure it has already written the 401 response and returns false.
     */
    private boolean authenticate(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            unauthorized(response, "缺少登入憑證");
            return false;
        }

        String token = header.substring(BEARER_PREFIX.length());
        try {
            JwtService.JwtIdentity identity = jwtService.extractIdentity(token);
            // A valid signature only proves the token was once issued. Role/status changes by an admin bump
            // member.token_version, so one indexed lookup per request makes revocation immediate. A missing "ver"
            // (pre-M0 token), a missing account, a disabled account or a stale version are all 401, which the
            // frontend turns into a forced logout.
            MemberRepository.AuthState state = memberRepository.findAuthState(identity.email());
            if (state == null || state.status() != Member.Status.ACTIVE
                    || identity.tokenVersion() == null || identity.tokenVersion() != state.tokenVersion()) {
                unauthorized(response, "登入憑證已失效，請重新登入");
                return false;
            }
            request.setAttribute("authenticatedEmail", identity.email());
            request.setAttribute("authenticatedRole", identity.role());
            return true;
        } catch (JwtException | IllegalArgumentException ex) {
            log.warn("JWT 驗證失敗: {}", ex.getMessage());
            unauthorized(response, "登入憑證無效或已過期");
            return false;
        }
    }

    /** Public routes whose behaviour depends on who is asking when a token is presented (task 090 R2). */
    private static boolean isOptionalAuthRoute(HttpServletRequest request) {
        return HttpMethod.POST.matches(request.getMethod()) && "/api/support/ask".equals(request.getRequestURI());
    }

    private boolean isPublic(HttpServletRequest request) {
        return isPublicRoute(request.getMethod(), request.getRequestURI());
    }

    /**
     * The single public-route policy. Also read by {@code OpenApiConfig} so the published spec marks exactly these
     * operations as needing no bearer token instead of keeping a second, driftable list.
     */
    public static boolean isPublicRoute(String method, String path) {
        if (HttpMethod.OPTIONS.matches(method)) {
            return true;
        }
        if (HttpMethod.POST.matches(method)
                && (path.equals("/api/auth/register")
                || path.equals("/api/auth/login")
                || path.equals("/api/auth/forgot-password")
                || path.equals("/api/auth/reset-password")
                || path.equals("/api/payments/callback")
                || path.equals("/api/payments/ecpay/callback")
                || path.equals("/api/support/ask"))) {
            return true;
        }
        // 商品圖片隨公開商品目錄顯示；限定為伺服器產生的「UUID.副檔名」單層檔名，任何含 .. 或子目錄的路徑都不公開。
        // API 文件（springdoc）：僅 GET、僅其固定路徑；API_DOCS_ENABLED=false 時 springdoc 不註冊 handler，會直接 404。
        return HttpMethod.GET.matches(method)
                && (path.equals("/api/products/available")
                || path.equals("/api/support/status")
                || path.matches("/api/products/[^/]+/reviews")
                || path.matches("/api/products/[^/]+/recommendations")
                || path.matches("/uploads/products/[0-9a-f-]{36}\\.(jpg|png|webp)")
                || path.equals("/v3/api-docs")
                || path.equals("/v3/api-docs.yaml")
                || path.equals("/v3/api-docs/swagger-config")
                || path.equals("/swagger-ui.html")
                || path.startsWith("/swagger-ui/"));
    }

    private void unauthorized(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(objectMapper.writeValueAsString(ApiResponse.fail(message)));
    }
}
