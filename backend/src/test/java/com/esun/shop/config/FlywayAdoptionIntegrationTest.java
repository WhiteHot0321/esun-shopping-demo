package com.esun.shop.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

@Testcontainers
class FlywayAdoptionIntegrationTest {

    @Container
    static final MySQLContainer<?> EMPTY = mysql();

    // The legacy initdb scripts that make up the Flyway V1 baseline. The official mysql image executes this exact
    // chain; no application-side SQL splitting is used.
    private static final List<String> V1_LEGACY_SCRIPTS = List.of(
            "01_schema.sql", "02_data.sql", "03_stored_procedures.sql", "04_add_order_request.sql", "04_faq.sql",
            "04_member.sql", "05_password_reset_token.sql", "06_member_profile.sql", "07_shipping_address.sql",
            "08_shopping_cart.sql", "09_product_review.sql", "10_product_management.sql", "11_order_status.sql",
            "12_audit_log.sql", "13_payment.sql", "14_coupon.sql", "15_recommendation.sql");

    @Container
    static final MySQLContainer<?> LEGACY = legacyChain(V1_LEGACY_SCRIPTS);

    @Container
    static final MySQLContainer<?> INVALID = legacyChain(V1_LEGACY_SCRIPTS);

    // The whole legacy chain, including the scripts that mirror Flyway V2 to V6, as a fresh dev database gets it.
    @Container
    static final MySQLContainer<?> FULL_LEGACY = legacyChain(Stream.concat(V1_LEGACY_SCRIPTS.stream(),
            Stream.of("16_member_admin.sql", "17_rag_policy_source.sql",
                    "18_ops_dashboard_indexes.sql", "19_demo_p2_data_fixes.sql",
                    "20_audit_log_append_only.sql")).toList());

    @Test
    void migratesEmptySchemaAndAdoptsOnlyExactLegacyStructureWithoutChangingData() {
        Flyway emptyFlyway = flyway(dataSource(EMPTY));
        assertThat(emptyFlyway.migrate().migrationsExecuted).isEqualTo(6);
        assertThat(emptyFlyway.migrate().migrationsExecuted).isZero();
        JdbcTemplate emptyJdbc = jdbc(EMPTY);
        assertThat(routineCount(emptyJdbc)).isEqualTo(3);

        JdbcTemplate invalidJdbc = jdbc(INVALID);
        JdbcTemplate invalidFixtureAdmin = jdbcAsRoot(INVALID);
        // Root changes only disposable fixtures; adoption always uses the restricted account.
        assertThatThrownBy(() -> new FlywayAdoptionConfiguration()
                .flywayMigrationStrategy(dataSource(INVALID), true).migrate(flyway(dataSource(INVALID))))
                .isInstanceOf(FlywayException.class).hasMessageContaining("routine definitions are not visible");
        assertThat(invalidJdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'flyway_schema_history'", Integer.class)).isZero();
        grantRoutineVisibility(invalidFixtureAdmin);
        assertRejectedMutation(invalidJdbc, invalidFixtureAdmin,
                "ALTER TABLE shopping_cart DROP INDEX uk_shopping_cart_member_product",
                "ALTER TABLE shopping_cart ADD CONSTRAINT uk_shopping_cart_member_product UNIQUE (member_id, product_id)");
        assertRejectedMutation(invalidJdbc, invalidFixtureAdmin,
                "ALTER TABLE shipping_address MODIFY default_member_id BIGINT GENERATED ALWAYS AS (CASE WHEN is_default THEN member_id + 1 ELSE NULL END) STORED",
                "ALTER TABLE shipping_address MODIFY default_member_id BIGINT GENERATED ALWAYS AS (CASE WHEN is_default THEN member_id ELSE NULL END) STORED");
        assertRejectedMutation(invalidJdbc, invalidFixtureAdmin,
                "ALTER TABLE product ALTER CHECK product_chk_1 NOT ENFORCED",
                "ALTER TABLE product ALTER CHECK product_chk_1 ENFORCED");
        assertRejectedMutation(invalidJdbc, invalidFixtureAdmin,
                "ALTER TABLE product_image MODIFY image_url VARCHAR(499) NOT NULL",
                "ALTER TABLE product_image MODIFY image_url VARCHAR(500) NOT NULL");
        String originalRoutine = invalidFixtureAdmin.queryForObject(
                "SHOW CREATE PROCEDURE sp_get_available_products", (rs, row) -> rs.getString("Create Procedure"));
        invalidFixtureAdmin.execute("DROP PROCEDURE sp_get_available_products");
        assertRejected(invalidJdbc);
        invalidFixtureAdmin.execute(originalRoutine);
        invalidFixtureAdmin.execute("DROP PROCEDURE sp_get_available_products");
        assertThat(originalRoutine).contains("`sp_get_available_products`()");
        invalidFixtureAdmin.execute(originalRoutine.replace("`sp_get_available_products`()",
                "`sp_get_available_products`(IN unexpected_arg INT)"));
        assertRejected(invalidJdbc);
        invalidFixtureAdmin.execute("DROP PROCEDURE sp_get_available_products");
        invalidFixtureAdmin.execute(originalRoutine);
        invalidFixtureAdmin.execute("DROP PROCEDURE sp_get_available_products");
        assertThat(originalRoutine).contains("quantity > 0");
        invalidFixtureAdmin.execute(originalRoutine.replace("quantity > 0", "quantity >= 0"));
        assertRejected(invalidJdbc);

        JdbcTemplate legacyJdbc = jdbc(LEGACY);
        grantRoutineVisibility(jdbcAsRoot(LEGACY));
        assertThat(legacyJdbc.queryForObject("SELECT COUNT(*) FROM product WHERE product_id = 'P001'", Integer.class)).isEqualTo(1);
        assertThat(FlywayAdoptionConfiguration.schemaFingerprint(dataSource(LEGACY)))
                .isEqualTo(FlywayAdoptionConfiguration.SUPPORTED_LEGACY_FINGERPRINT);

        // Rows as the code before task 101 left them: V5 must repair these and nothing else.
        legacyJdbc.update("UPDATE faq SET answer = '目前支援信用卡付款與貨到付款兩種方式，結帳時可自由選擇。' WHERE question = '目前提供哪些付款方式？'");
        legacyJdbc.update("UPDATE product SET product_name = '&lt;限量版&gt; 5&quot; &#39;A&#39; &amp; B' WHERE product_id = 'P001'");
        String untouchedName = legacyJdbc.queryForObject("SELECT product_name FROM product WHERE product_id = 'P002'", String.class);

        new FlywayAdoptionConfiguration().flywayMigrationStrategy(dataSource(LEGACY), true)
                .migrate(Flyway.configure().configuration(flyway(dataSource(LEGACY)).getConfiguration()).target("5").load());
        // A database at V5 on which somebody already ran script 20 by hand: V6 must still go through.
        new ResourceDatabasePopulator(new FileSystemResource("DB/20_audit_log_append_only.sql"))
                .execute(Objects.requireNonNull(jdbcAsRoot(LEGACY).getDataSource()));
        Flyway legacyFlyway = flyway(dataSource(LEGACY));
        assertThat(legacyFlyway.migrate().migrationsExecuted).isEqualTo(1);
        assertThat(legacyJdbc.queryForObject("SELECT quantity FROM product WHERE product_id = 'P001'", Integer.class)).isEqualTo(5);
        assertThat(legacyJdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1 AND version = '1'", Integer.class)).isEqualTo(1);
        assertThat(legacyJdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1 AND version = '2'", Integer.class)).isEqualTo(1);
        assertThat(legacyJdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1 AND version = '3'", Integer.class)).isEqualTo(1);
        assertThat(legacyJdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1 AND version = '4'", Integer.class)).isEqualTo(1);
        assertThat(legacyJdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1 AND version = '5'", Integer.class)).isEqualTo(1);
        assertThat(legacyJdbc.queryForObject("SELECT answer FROM faq WHERE question = '目前提供哪些付款方式？'", String.class))
                .contains("暫不支援貨到付款");
        assertThat(legacyJdbc.queryForObject("SELECT product_name FROM product WHERE product_id = 'P001'", String.class))
                .isEqualTo("<限量版> 5\" 'A' &amp; B");
        assertThat(legacyJdbc.queryForObject("SELECT product_name FROM product WHERE product_id = 'P002'", String.class))
                .isEqualTo(untouchedName);
        assertThat(dashboardIndexSignature(legacyJdbc)).isEqualTo(dashboardIndexSignature(emptyJdbc));
        assertThat(auditTriggerSignature(jdbcAsRoot(LEGACY))).isEqualTo(auditTriggerSignature(jdbcAsRoot(EMPTY)));
        assertThat(legacyFlyway.migrate().migrationsExecuted).isZero();
        assertThat(memberAdminColumnSignature(legacyJdbc)).isEqualTo(memberAdminColumnSignature(emptyJdbc));
        assertThat(memberStatusCheckClause(legacyJdbc)).isEqualTo(memberStatusCheckClause(emptyJdbc));
        assertThat(docEmbeddingColumnSignature(legacyJdbc)).isEqualTo(docEmbeddingColumnSignature(emptyJdbc));

        // The legacy chain's 16/17/18 scripts must produce what Flyway V2/V3/V4 produce.
        JdbcTemplate fullLegacyJdbc = jdbc(FULL_LEGACY);
        assertThat(memberAdminColumnSignature(fullLegacyJdbc)).isEqualTo(memberAdminColumnSignature(emptyJdbc));
        assertThat(memberStatusCheckClause(fullLegacyJdbc)).isEqualTo(memberStatusCheckClause(emptyJdbc));
        assertThat(docEmbeddingColumnSignature(fullLegacyJdbc)).isEqualTo(docEmbeddingColumnSignature(emptyJdbc))
                .contains("source_type|enum('product','faq','policy')|NO|<NULL>",
                        "embed_model|varchar(100)|YES|<NULL>");
        assertThat(dashboardIndexSignature(fullLegacyJdbc)).isEqualTo(dashboardIndexSignature(emptyJdbc))
                .containsExactly("payment|idx_payment_status_updated|1|status", "payment|idx_payment_status_updated|2|updated_at",
                        "shop_order|idx_shop_order_pay_status|1|pay_status", "shop_order|idx_shop_order_pay_status|2|order_status");

        // Same data fix through the script a dev database gets by hand.
        fullLegacyJdbc.update("UPDATE product SET product_name = '&lt;b&gt;' WHERE product_id = 'P001'");
        new ResourceDatabasePopulator(new FileSystemResource("DB/19_demo_p2_data_fixes.sql")).execute(dataSource(FULL_LEGACY));
        assertThat(fullLegacyJdbc.queryForObject("SELECT product_name FROM product WHERE product_id = 'P001'", String.class))
                .isEqualTo("<b>");

        // 20 and V6 must create the same triggers; 20 is run by hand on existing dev databases, as root and possibly twice.
        new ResourceDatabasePopulator(new FileSystemResource("DB/20_audit_log_append_only.sql"))
                .execute(Objects.requireNonNull(jdbcAsRoot(FULL_LEGACY).getDataSource()));
        assertThat(auditTriggerSignature(jdbcAsRoot(FULL_LEGACY))).isEqualTo(auditTriggerSignature(jdbcAsRoot(EMPTY)))
                .hasSize(2);

        // 18 is run by hand on existing dev databases, so a second run must be a no-op.
        new ResourceDatabasePopulator(new FileSystemResource("DB/18_ops_dashboard_indexes.sql")).execute(dataSource(FULL_LEGACY));
        assertThat(dashboardIndexSignature(fullLegacyJdbc)).hasSize(4);
    }

    private static List<String> auditTriggerSignature(JdbcTemplate jdbc) {
        return jdbc.queryForList("""
                SELECT CONCAT_WS('|', trigger_name, action_timing, event_manipulation, event_object_table, action_statement)
                FROM information_schema.triggers WHERE trigger_schema = 'esun_shop' ORDER BY trigger_name
                """, String.class);
    }

    private static List<String> dashboardIndexSignature(JdbcTemplate jdbc) {
        return jdbc.queryForList("""
                SELECT CONCAT(table_name, '|', index_name, '|', seq_in_index, '|', column_name)
                FROM information_schema.statistics
                WHERE table_schema = DATABASE()
                  AND index_name IN ('idx_shop_order_pay_status', 'idx_payment_status_updated')
                ORDER BY table_name, index_name, seq_in_index
                """, String.class);
    }

    private static MySQLContainer<?> legacyChain(List<String> scripts) {
        MySQLContainer<?> container = mysql();
        for (String script : scripts) {
            container.withCopyFileToContainer(MountableFile.forHostPath("DB/" + script), "/docker-entrypoint-initdb.d/" + script);
        }
        return container;
    }

    private static MySQLContainer<?> mysql() {
        // Task 092: same timezone convention as AbstractMySqlIntegrationTest (server clock and JDBC URL on Asia/Taipei).
        return new MySQLContainer<>("mysql:8.0").withDatabaseName("esun_shop").withUsername("test").withPassword("test")
                .withUrlParam("serverTimezone", "Asia/Taipei")
                // V6 creates triggers as the non-SUPER user "test"; production and development run Flyway as root.
                .withCommand("--log-bin-trust-function-creators=1", "--character-set-server=utf8mb4", "--collation-server=utf8mb4_unicode_ci", "--character-set-client-handshake=FALSE",
                        "--default-time-zone=+08:00");
    }

    private static int routineCount(JdbcTemplate jdbc) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.routines WHERE routine_schema = DATABASE() AND routine_type = 'PROCEDURE' AND routine_name IN ('sp_add_product', 'sp_get_available_products', 'sp_decrease_stock')", Integer.class);
    }

    private static List<String> memberAdminColumnSignature(JdbcTemplate jdbc) {
        return jdbc.queryForList("""
                SELECT CONCAT(column_name, '|', column_type, '|', is_nullable, '|', COALESCE(column_default, '<NULL>'))
                FROM information_schema.columns
                WHERE table_schema = DATABASE()
                  AND table_name = 'member'
                  AND column_name IN ('status', 'token_version')
                ORDER BY ordinal_position
                """, String.class);
    }

    private static List<String> docEmbeddingColumnSignature(JdbcTemplate jdbc) {
        return jdbc.queryForList("""
                SELECT CONCAT(column_name, '|', column_type, '|', is_nullable, '|', COALESCE(column_default, '<NULL>'))
                FROM information_schema.columns
                WHERE table_schema = DATABASE()
                  AND table_name = 'doc_embedding'
                ORDER BY ordinal_position
                """, String.class);
    }

    private static String memberStatusCheckClause(JdbcTemplate jdbc) {
        return jdbc.queryForObject("""
                SELECT check_clause
                FROM information_schema.check_constraints
                WHERE constraint_schema = DATABASE()
                  AND constraint_name = 'chk_member_status'
                """, String.class);
    }

    private static Flyway flyway(DataSource dataSource) {
        return Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").baselineOnMigrate(false).load();
    }

    private static DataSource dataSource(MySQLContainer<?> container) {
        return new DriverManagerDataSource(container.getJdbcUrl(), container.getUsername(), container.getPassword());
    }

    private static JdbcTemplate jdbc(MySQLContainer<?> container) {
        return new JdbcTemplate(dataSource(container));
    }

    private static JdbcTemplate jdbcAsRoot(MySQLContainer<?> container) {
        return new JdbcTemplate(new DriverManagerDataSource(container.getJdbcUrl(), "root", container.getPassword()));
    }

    private static void grantRoutineVisibility(JdbcTemplate admin) {
        admin.execute("GRANT SHOW_ROUTINE ON *.* TO 'test'@'%'");
    }

    private static void assertRejectedMutation(JdbcTemplate app, JdbcTemplate admin, String mutation, String restore) {
        admin.execute(mutation);
        try {
            assertRejected(app);
        } finally {
            admin.execute(restore);
        }
    }

    private static void assertRejected(JdbcTemplate app) {
        DataSource source = app.getDataSource();
        assertThatThrownBy(() -> new FlywayAdoptionConfiguration().flywayMigrationStrategy(source, true)
                .migrate(flyway(source)))
                .isInstanceOf(FlywayException.class).hasMessageContaining("Unsupported existing schema");
        assertThat(app.queryForObject("SELECT quantity FROM product WHERE product_id = 'P001'", Integer.class)).isEqualTo(5);
        assertThat(app.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'flyway_schema_history'", Integer.class)).isZero();
    }
}
