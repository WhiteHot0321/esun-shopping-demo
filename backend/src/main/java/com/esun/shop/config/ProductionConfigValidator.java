package com.esun.shop.config;

import jakarta.annotation.PostConstruct;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Refuses to start the {@code prod} profile with configuration that would be unsafe on the public internet:
 * a forgeable JWT secret, the well-known dev database password, a payment sandbox that lets buyers mark their own
 * orders paid, or CORS that trusts every origin.
 *
 * <p>{@code application-prod.yml} already removes the dev defaults, so a forgotten variable fails on an unresolved
 * placeholder; this check covers values that are set but weak or dev-only. Every violation is reported at once and
 * names only the setting - never its value - because startup failures end up in logs and CI output.
 */
@Component
@Profile("prod")
public class ProductionConfigValidator {

    static final int MIN_JWT_SECRET_BYTES = 32;
    /** A random 32-byte secret in hex or base64 has far more; "aaaa..." and padded words do not. */
    private static final int MIN_JWT_SECRET_DISTINCT_CHARS = 10;
    /** Words a template or a person writes. All are long enough that a random hex or base64 secret never contains one. */
    private static final List<String> PLACEHOLDER_MARKERS = List.of("dev-only", "change", "secret", "replace", "placeholder",
            "example", "password", "production", "set-this", "fill-in", "insert", "random");
    private static final String ECPAY_LIVE_HOST = "payment.ecpay.com.tw";
    private static final String ECPAY_STAGE_HOST = "payment-stage.ecpay.com.tw";
    /** ECPay's documented test merchant: its HashKey/HashIV are public, so anyone could sign a "paid" callback. */
    private static final String ECPAY_PUBLIC_TEST_MERCHANT = "3002607";
    private static final Set<String> WEAK_DB_PASSWORDS = Set.of("123456", "password", "root", "changeme");
    private static final List<String> ECPAY_REQUIRED = List.of(
            "ecpay.merchant-id", "ecpay.hash-key", "ecpay.hash-iv",
            "ecpay.payment-url", "ecpay.callback-url", "ecpay.return-url");

    private final Environment env;

    public ProductionConfigValidator(Environment env) {
        this.env = env;
    }

    @PostConstruct
    void validateOnStartup() {
        List<String> violations = validate(env);
        if (!violations.isEmpty()) {
            throw new IllegalStateException("Refusing to start with unsafe production configuration:\n - "
                    + String.join("\n - ", violations));
        }
    }

    static List<String> validate(Environment env) {
        List<String> violations = new ArrayList<>();

        validateJwtSecret(env.getProperty("jwt.secret", ""), violations);

        String dbPassword = env.getProperty("spring.datasource.password", "");
        if (dbPassword.isBlank()) {
            violations.add("spring.datasource.password (DB_PASSWORD) must not be blank");
        } else if (WEAK_DB_PASSWORDS.contains(dbPassword.strip().toLowerCase(Locale.ROOT))) {
            violations.add("spring.datasource.password (DB_PASSWORD) is a well-known default");
        }

        if (env.getProperty("stock.redis.enabled", Boolean.class, false)
                && env.getProperty("spring.data.redis.password", "").isBlank()) {
            violations.add("spring.data.redis.password (REDIS_PASSWORD) is required when stock.redis.enabled=true");
        }

        if (env.getProperty("springdoc.api-docs.enabled", Boolean.class, false)
                || env.getProperty("springdoc.swagger-ui.enabled", Boolean.class, false)) {
            violations.add("API_DOCS_ENABLED must not be true in production (it publishes the full endpoint list)");
        }

        String provider = env.getProperty("payment.provider", "none");
        if ("sandbox".equalsIgnoreCase(provider)) {
            violations.add("payment.provider=sandbox lets buyers mark their own orders paid; use none or ecpay");
        } else if ("ecpay".equalsIgnoreCase(provider)) {
            if (env.getProperty("payment.callback-secret", "").isBlank()) {
                violations.add("payment.callback-secret (PAYMENT_CALLBACK_SECRET) is required when payment.provider=ecpay");
            }
            for (String key : ECPAY_REQUIRED) {
                if (env.getProperty(key, "").isBlank()) {
                    violations.add(key + " is required when payment.provider=ecpay");
                }
            }
            validateEcpayValues(env, violations);
        }

        validateCorsOrigins(env.getProperty("cors.allowed-origins", ""), violations);
        return violations;
    }

    private static void validateJwtSecret(String secret, List<String> violations) {
        String stripped = secret.strip();
        if (stripped.getBytes(StandardCharsets.UTF_8).length < MIN_JWT_SECRET_BYTES) {
            violations.add("jwt.secret (JWT_SECRET) must be at least " + MIN_JWT_SECRET_BYTES
                    + " bytes, not counting surrounding whitespace");
            return;
        }
        String lower = stripped.toLowerCase(Locale.ROOT);
        if (PLACEHOLDER_MARKERS.stream().anyMatch(lower::contains)) {
            violations.add("jwt.secret (JWT_SECRET) is a placeholder or the well-known dev-only value");
        } else if (stripped.chars().distinct().count() < MIN_JWT_SECRET_DISTINCT_CHARS) {
            violations.add("jwt.secret (JWT_SECRET) is not random; generate one, e.g. openssl rand -base64 48");
        }
    }

    /**
     * Values that are present but would send buyers to the wrong place or accept forged results. The stage environment
     * takes test cards and simulated payments, so a shop on the public internet must opt in to it explicitly.
     */
    private static void validateEcpayValues(Environment env, List<String> violations) {
        boolean allowStage = env.getProperty("ecpay.allow-stage", Boolean.class, false);

        String paymentUrl = env.getProperty("ecpay.payment-url", "");
        if (!paymentUrl.isBlank()) {
            String host = httpsHost(paymentUrl);
            if (ECPAY_STAGE_HOST.equals(host)) {
                if (!allowStage) {
                    violations.add("ecpay.payment-url is ECPay's stage environment, where nobody really pays; "
                            + "set ECPAY_ALLOW_STAGE=true only for a test deployment");
                }
            } else if (!ECPAY_LIVE_HOST.equals(host)) {
                violations.add("ecpay.payment-url must be an https URL on " + ECPAY_LIVE_HOST);
            }
        }

        String merchantId = env.getProperty("ecpay.merchant-id", "");
        if (!merchantId.isBlank() && (!merchantId.matches("\\d{1,10}") || merchantId.matches("(\\d)\\1*")
                || "1234567890".startsWith(merchantId))) {
            violations.add("ecpay.merchant-id must be the merchant id ECPay issued, not a placeholder");
        } else if (ECPAY_PUBLIC_TEST_MERCHANT.equals(merchantId) && !allowStage) {
            violations.add("ecpay.merchant-id is ECPay's public test merchant, whose keys anyone can use to forge a payment");
        }

        for (String key : List.of("ecpay.callback-url", "ecpay.return-url")) {
            String url = env.getProperty(key, "");
            if (!url.isBlank() && httpsHost(url) == null) {
                violations.add(key + " must be an https URL");
            }
        }
    }

    /** The lower-cased host of an https URL, or null when the value is anything else. */
    private static String httpsHost(String url) {
        try {
            URI uri = URI.create(url);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getRawUserInfo() == null
                    ? uri.getHost().toLowerCase(Locale.ROOT) : null;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static void validateCorsOrigins(String raw, List<String> violations) {
        String[] origins = raw.isBlank() ? new String[0] : raw.split(",");
        if (origins.length == 0) {
            violations.add("cors.allowed-origins (CORS_ALLOWED_ORIGINS) must list the public frontend origin");
            return;
        }
        for (String origin : origins) {
            if (!isPlainOrigin(origin.trim())) {
                violations.add("cors.allowed-origins (CORS_ALLOWED_ORIGINS) has an entry that is not a plain "
                        + "http(s) origin such as https://shop.example.com (wildcards and paths are rejected)");
                return;
            }
        }
    }

    private static boolean isPlainOrigin(String origin) {
        try {
            URI uri = URI.create(origin);
            boolean httpScheme = "http".equals(uri.getScheme()) || "https".equals(uri.getScheme());
            String path = uri.getPath();
            return httpScheme && uri.getHost() != null && !uri.getHost().contains("*")
                    && uri.getRawUserInfo() == null
                    && (path == null || path.isEmpty()) && uri.getQuery() == null && uri.getFragment() == null;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
