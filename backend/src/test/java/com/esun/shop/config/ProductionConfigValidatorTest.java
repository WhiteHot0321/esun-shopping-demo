package com.esun.shop.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Phase 3.3 #18 B1: the prod profile must refuse to start on configuration that is unsafe on the public internet,
 * and must say which setting is wrong without echoing its value.
 */
class ProductionConfigValidatorTest {

    private static final String STRONG_SECRET = "x7Qp9-vK2mRt8Zw4Lc6Nd1Hf3Jg5Bs0Ya-unit-only";
    private static final String GOOD_ORIGIN = "https://shop.example.com";

    /** A configuration that passes every rule; each test breaks exactly one thing. */
    private static MockEnvironment valid() {
        return new MockEnvironment()
                .withProperty("jwt.secret", STRONG_SECRET)
                .withProperty("spring.datasource.password", "S3cure-db-pass-4f9a")
                .withProperty("payment.provider", "none")
                .withProperty("cors.allowed-origins", GOOD_ORIGIN);
    }

    private static List<String> violations(MockEnvironment env) {
        return ProductionConfigValidator.validate(env);
    }

    @Test
    void validConfiguration_hasNoViolations() {
        assertThat(violations(valid())).isEmpty();
    }

    @Test
    void jwtSecret_missingOrShort_isRejected() {
        assertThat(violations(valid().withProperty("jwt.secret", ""))).anyMatch(v -> v.contains("JWT_SECRET"));
        assertThat(violations(valid().withProperty("jwt.secret", "too-short"))).anyMatch(v -> v.contains("JWT_SECRET"));
    }

    @Test
    void jwtSecret_devOnlyValue_isRejectedEvenWhenLongEnough() {
        String devSecret = "dev-only-insecure-secret-change-me-please-32bytes";
        assertThat(violations(valid().withProperty("jwt.secret", devSecret)))
                .anyMatch(v -> v.contains("JWT_SECRET") && v.contains("dev-only"));
    }

    @Test
    void jwtSecret_whitespacePlaceholderOrRepetition_isRejectedEvenWhenLongEnough() {
        for (String bad : List.of(" ".repeat(48), "replace-this-with-a-random-production-secret-123456789",
                "Example-Value-0123456789-abcdefghijklmnop", "\t" + "short-secret" + " ".repeat(40),
                "  dev-only-insecure-secret-change-me-please-32bytes", "DEV-ONLY-insecure-secret-0123456789abcdef",
                "please-change-me-0123456789-abcdefghijkl", "a".repeat(64), "abcabcabcabcabcabcabcabcabcabcabcabcabc")) {
            assertThat(violations(valid().withProperty("jwt.secret", bad)))
                    .as("jwt secret [%s]", bad).hasSize(1).allMatch(v -> v.contains("JWT_SECRET"));
        }
        // what the docs tell people to generate: openssl rand -hex 32 / -base64 48
        for (String good : List.of("9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08",
                "q83vEjRWeJCrze8SNFZ4kKvN7xI0VniQq83vEjRWeJCrze8SNFZ4kKvN7xI0VniQ")) {
            assertThat(violations(valid().withProperty("jwt.secret", good))).isEmpty();
        }
    }

    @Test
    void jwtSecret_generatedAsDocumented_isAlwaysAccepted() {
        var random = new java.security.SecureRandom();
        for (int i = 0; i < 2000; i++) {
            byte[] bytes = new byte[i % 2 == 0 ? 48 : 32];
            random.nextBytes(bytes);
            String secret = i % 2 == 0 ? java.util.Base64.getEncoder().encodeToString(bytes)
                    : java.util.HexFormat.of().formatHex(bytes);
            assertThat(violations(valid().withProperty("jwt.secret", secret))).isEmpty();
        }
    }

    @Test
    void dbPassword_blankOrKnownDefault_isRejected() {
        assertThat(violations(valid().withProperty("spring.datasource.password", " ")))
                .anyMatch(v -> v.contains("DB_PASSWORD"));
        for (String weak : List.of("123456", "password", "root", "changeme", "PassWord", " 123456 ")) {
            assertThat(violations(valid().withProperty("spring.datasource.password", weak)))
                    .as("db password [%s]", weak)
                    .anyMatch(v -> v.contains("DB_PASSWORD"));
        }
    }

    @Test
    void apiDocs_enabledInProd_isRejected() {
        assertThat(violations(valid().withProperty("springdoc.api-docs.enabled", "true")))
                .anyMatch(v -> v.contains("API_DOCS_ENABLED"));
        assertThat(violations(valid().withProperty("springdoc.swagger-ui.enabled", "true")))
                .anyMatch(v -> v.contains("API_DOCS_ENABLED"));
        assertThat(violations(valid()
                .withProperty("springdoc.api-docs.enabled", "false")
                .withProperty("springdoc.swagger-ui.enabled", "false"))).isEmpty();
    }

    @Test
    void redisPassword_requiredOnlyWhenStockRedisEnabled() {
        assertThat(violations(valid())).isEmpty();
        assertThat(violations(valid().withProperty("stock.redis.enabled", "true")))
                .anyMatch(v -> v.contains("REDIS_PASSWORD"));
        assertThat(violations(valid()
                .withProperty("stock.redis.enabled", "true")
                .withProperty("spring.data.redis.password", "redis-pass-9d2"))).isEmpty();
    }

    @Test
    void paymentSandbox_isRejected() {
        assertThat(violations(valid().withProperty("payment.provider", "sandbox")))
                .anyMatch(v -> v.contains("sandbox"));
    }

    @Test
    void ecpay_requiresEveryEcpaySetting() {
        List<String> found = violations(valid().withProperty("payment.provider", "ecpay"));
        assertThat(found).hasSize(7) // six ecpay.* settings + the callback secret
                .anyMatch(v -> v.contains("ecpay.hash-key"))
                .anyMatch(v -> v.contains("ecpay.callback-url"))
                .anyMatch(v -> v.contains("PAYMENT_CALLBACK_SECRET"));

        assertThat(violations(completeEcpay())).isEmpty();
    }

    @Test
    void ecpay_missingCallbackSecret_isRejected_evenWhenEverythingElseIsSet() {
        assertThat(violations(completeEcpay().withProperty("payment.callback-secret", " ")))
                .hasSize(1)
                .allMatch(v -> v.contains("PAYMENT_CALLBACK_SECRET"));
    }

    @Test
    void ecpay_eachMissingSetting_isRejectedOnItsOwn() {
        for (String key : ECPAY_KEYS) {
            assertThat(violations(completeEcpay().withProperty("ecpay." + key, "")))
                    .as("missing ecpay.%s", key)
                    .hasSize(1)
                    .allMatch(v -> v.contains("ecpay." + key));
        }
    }

    private static final List<String> ECPAY_KEYS =
            List.of("merchant-id", "hash-key", "hash-iv", "payment-url", "callback-url", "return-url");

    private static MockEnvironment completeEcpay() {
        MockEnvironment complete = valid()
                .withProperty("payment.provider", "ecpay")
                .withProperty("payment.callback-secret", "callback-secret-4b7e-0123456789");
        return complete
                .withProperty("ecpay.merchant-id", "2045718")
                .withProperty("ecpay.hash-key", "hash-key-value")
                .withProperty("ecpay.hash-iv", "hash-iv-value")
                .withProperty("ecpay.payment-url", "https://payment.ecpay.com.tw/Cashier/AioCheckOut/V5")
                .withProperty("ecpay.callback-url", "https://shop.example.com/api/payments/ecpay/callback")
                .withProperty("ecpay.return-url", "https://shop.example.com/");
    }

    @Test
    void ecpay_wrongOrInsecureUrls_areRejectedOnTheirOwn() {
        for (String key : List.of("payment-url", "callback-url", "return-url")) {
            for (String bad : List.of("configured", "http://payment.ecpay.com.tw/x", "//payment.ecpay.com.tw", "https://",
                    "https://payment.ecpay.com.tw@evil.example.com/x")) {
                assertThat(violations(completeEcpay().withProperty("ecpay." + key, bad)))
                        .as("ecpay.%s = %s", key, bad).hasSize(1).allMatch(v -> v.contains("ecpay." + key));
            }
        }
        for (String otherHost : List.of("https://pay.example.com/x", "https://payment.ecpay.com.tw.evil.example.com/x")) {
            assertThat(violations(completeEcpay().withProperty("ecpay.payment-url", otherHost)))
                    .as(otherHost).hasSize(1).allMatch(v -> v.contains("ecpay.payment-url"));
        }
    }

    @Test
    void ecpay_stageEnvironment_needsAnExplicitOptIn() {
        MockEnvironment stage = completeEcpay()
                .withProperty("ecpay.payment-url", "https://payment-stage.ecpay.com.tw/Cashier/AioCheckOut/V5")
                .withProperty("ecpay.merchant-id", "3002607");
        assertThat(violations(stage)).hasSize(2)
                .anyMatch(v -> v.contains("ECPAY_ALLOW_STAGE"))
                .anyMatch(v -> v.contains("public test merchant"));
        assertThat(violations(stage.withProperty("ecpay.allow-stage", "true"))).isEmpty();
    }

    @Test
    void ecpay_publicTestMerchantOrPlaceholderId_isRejectedOnTheLiveUrl() {
        for (String bad : List.of("3002607", "configured", " 1234567", "0000000", "1111111", "1234567")) {
            assertThat(violations(completeEcpay().withProperty("ecpay.merchant-id", bad)))
                    .as("merchant id [%s]", bad).hasSize(1).allMatch(v -> v.contains("ecpay.merchant-id"));
        }
    }

    @Test
    void prodYml_hasNoSilentDefaultsForSecurityCriticalPaymentSettings() throws Exception {
        var sources = new YamlPropertySourceLoader().load("prod", new ClassPathResource("application-prod.yml"));
        assertThat(sources).hasSize(1);
        var yml = sources.get(0);

        assertThat(yml.getProperty("payment.provider")).isEqualTo("${PAYMENT_PROVIDER}");
        assertThat(yml.getProperty("payment.callback-secret")).isEqualTo("${PAYMENT_CALLBACK_SECRET}");
        assertThat(yml.getProperty("springdoc.api-docs.enabled")).isEqualTo("${API_DOCS_ENABLED:false}");
        assertThat(yml.getProperty("springdoc.swagger-ui.enabled")).isEqualTo("${API_DOCS_ENABLED:false}");
    }

    @Test
    void corsOrigins_missingWildcardOrMalformed_areRejected() {
        for (String bad : List.of("", "*", "https://*.example.com", "shop.example.com",
                "https://shop.example.com/app", "ftp://shop.example.com", "https://ok.example.com,*",
                "https://user@shop.example.com", "https://user:password@shop.example.com",
                "https://@shop.example.com", "https://ok.example.com,https://user@shop.example.com")) {
            assertThat(violations(valid().withProperty("cors.allowed-origins", bad)))
                    .as("origins [%s]", bad)
                    .anyMatch(v -> v.contains("CORS_ALLOWED_ORIGINS"));
        }
    }

    @Test
    void corsOrigins_multipleValidOrigins_areAccepted() {
        assertThat(violations(valid().withProperty("cors.allowed-origins",
                "https://shop.example.com, https://www.example.com:8443"))).isEmpty();
    }

    @Test
    void everyViolationIsReported_andNoValueIsEchoed() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("jwt.secret", "leaky-short-secret")
                .withProperty("spring.datasource.password", "123456")
                .withProperty("payment.provider", "sandbox")
                .withProperty("springdoc.api-docs.enabled", "true")
                .withProperty("cors.allowed-origins", "*");

        List<String> found = violations(env);

        assertThat(found).hasSize(5);
        assertThat(String.join("\n", found)).doesNotContain("leaky-short-secret").doesNotContain("123456");
    }

    // --- wiring: the check really runs at startup, and only under the prod profile ---

    private ApplicationContextRunner runner(boolean prod) {
        return new ApplicationContextRunner()
                .withUserConfiguration(ProductionConfigValidator.class)
                .withInitializer(ctx -> {
                    if (prod) {
                        ctx.getEnvironment().setActiveProfiles("prod");
                    }
                });
    }

    @Test
    void prodProfile_withUnsafeConfig_failsStartup_namingTheSetting() {
        runner(true).withPropertyValues("jwt.secret=short", "cors.allowed-origins=" + GOOD_ORIGIN,
                        "spring.datasource.password=S3cure-db-pass-4f9a")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure()).rootCause()
                            .hasMessageContaining("JWT_SECRET")
                            .hasMessageNotContaining("=short");
                });
    }

    @Test
    void prodProfile_withApiDocsEnabled_failsStartup_namingTheSetting() {
        runner(true).withPropertyValues("jwt.secret=" + STRONG_SECRET, "cors.allowed-origins=" + GOOD_ORIGIN,
                        "spring.datasource.password=S3cure-db-pass-4f9a", "springdoc.api-docs.enabled=true")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure()).rootCause().hasMessageContaining("API_DOCS_ENABLED");
                });
    }

    @Test
    void prodProfile_withEcpayButNoCallbackSecret_failsStartup_withoutEchoingValues() {
        runner(true).withPropertyValues("jwt.secret=" + STRONG_SECRET, "cors.allowed-origins=" + GOOD_ORIGIN,
                        "spring.datasource.password=S3cure-db-pass-4f9a", "payment.provider=ecpay",
                        "ecpay.merchant-id=mid-value-1", "ecpay.hash-key=hash-key-value-2", "ecpay.hash-iv=hash-iv-value-3",
                        "ecpay.payment-url=https://pay.example.com", "ecpay.callback-url=https://shop.example.com/cb",
                        "ecpay.return-url=https://shop.example.com/")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure()).rootCause()
                            .hasMessageContaining("PAYMENT_CALLBACK_SECRET")
                            .hasMessageNotContaining("hash-key-value-2")
                            .hasMessageNotContaining("hash-iv-value-3");
                });
    }

    @Test
    void prodProfile_withSafeConfig_starts() {
        runner(true).withPropertyValues("jwt.secret=" + STRONG_SECRET, "cors.allowed-origins=" + GOOD_ORIGIN,
                        "spring.datasource.password=S3cure-db-pass-4f9a")
                .run(ctx -> assertThat(ctx).hasNotFailed().hasSingleBean(ProductionConfigValidator.class));
    }

    @Test
    void nonProdProfile_doesNotApplyTheCheck() {
        runner(false).run(ctx -> assertThat(ctx).hasNotFailed().doesNotHaveBean(ProductionConfigValidator.class));
    }
}
