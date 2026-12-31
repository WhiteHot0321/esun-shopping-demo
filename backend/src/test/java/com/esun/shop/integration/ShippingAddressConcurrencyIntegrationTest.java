package com.esun.shop.integration;

import com.esun.shop.model.Member;
import com.esun.shop.security.JwtService;
import com.esun.shop.service.ShippingAddressService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.Advised;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Task 111: address-book writes under real InnoDB contention. No sleeps and no luck: an outside connection holds a
 * lock that every request needs, the test waits until InnoDB reports all of them queued, then lets them go together.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class ShippingAddressConcurrencyIntegrationTest extends AbstractMySqlIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtService jwt;
    @Autowired ShippingAddressService service;

    private final List<Long> members = new ArrayList<>();
    private final ExecutorService pool = Executors.newFixedThreadPool(4);

    private record TestMember(long id, String token) {}

    @BeforeEach
    void noLeftovers() {
        members.clear();
    }

    @AfterEach
    void cleanUp() throws Exception {
        pool.shutdownNow();
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        for (long id : members) {
            jdbc.update("DELETE FROM shipping_address WHERE member_id = ?", id);
            jdbc.update("DELETE FROM member WHERE id = ?", id);
        }
    }

    /** The demo defect: these members are the newest, so all their inserts go to the same gap at the index tail. */
    @Test
    void newMembersSavingTheirFirstAddressTogetherAllSucceed() throws Exception {
        List<TestMember> newcomers = List.of(member(), member(), member(), member());

        List<Integer> statuses = releaseTogetherFromIndexTail(newcomers.stream()
                .<Callable<Integer>>map(m -> () -> create(m, "住家")).toList());

        assertThat(statuses).containsOnly(200);
        for (TestMember m : newcomers) assertOneDefaultAmong(m, 1);
    }

    /** A member who already has a default inserts into the same tail gap as a new member. */
    @Test
    void replacingADefaultDoesNotDeadlockWithANewMember() throws Exception {
        TestMember existing = member();
        long old = seedAddress(existing, true);
        TestMember newcomer = member();

        List<Integer> statuses = releaseTogetherFromIndexTail(List.of(
                () -> create(existing, "公司"), () -> create(newcomer, "住家")));

        assertThat(statuses).containsOnly(200);
        assertOneDefaultAmong(existing, 2);
        assertThat(isDefault(old)).isFalse();
        assertOneDefaultAmong(newcomer, 1);
    }

    /** Double submit by one new member: both are saved and exactly one ends up as the default. */
    @Test
    void sameMemberAddingTwoDefaultsTogetherKeepsBothAndOneDefault() throws Exception {
        TestMember m = member();

        List<Integer> statuses = releaseTogetherFromMemberRow(m, List.of(
                () -> create(m, "住家"), () -> create(m, "公司")));

        assertThat(statuses).containsOnly(200);
        assertOneDefaultAmong(m, 2);
    }

    /** Whichever runs first, the other must see its result instead of acting on a stale "this is the default". */
    @Test
    void deletingTheDefaultWhileChoosingAnotherKeepsOneDefault() throws Exception {
        TestMember m = member();
        long current = seedAddress(m, true);
        seedAddress(m, false);
        long chosen = seedAddress(m, false);

        List<Integer> statuses = releaseTogetherFromMemberRow(m, List.of(
                () -> send(m, post("/api/member/addresses/{id}/set-default", chosen)),
                () -> send(m, delete("/api/member/addresses/{id}", current))));

        assertThat(statuses).containsOnly(200);
        assertOneDefaultAmong(m, 2);
        assertThat(isDefault(chosen)).isTrue();
    }

    /**
     * A real InnoDB deadlock with the request as the victim: the outside transaction takes the request's second row
     * first, has far more to undo, and then asks for the row the request already changed.
     */
    @Test
    void aDeadlockVictimIsRetriedInANewTransaction() throws Exception {
        TestMember m = member();
        long current = seedAddress(m, true);
        long chosen = seedAddress(m, false);
        long before = deadlocks();

        try (Connection rival = rootConnection(); Connection observer = rootConnection()) {
            rival.setAutoCommit(false);
            try (var statement = rival.createStatement()) {
                for (int i = 0; i < 100; i++) {
                    statement.executeUpdate("INSERT INTO member (email, password_hash) VALUES ('" + UUID.randomUUID() + "', 'x')");
                }
                statement.executeQuery("SELECT id FROM shipping_address WHERE id = " + chosen + " FOR UPDATE").close();
                Future<Integer> request = pool.submit(
                        () -> send(m, post("/api/member/addresses/{id}/set-default", chosen)));
                await().atMost(Duration.ofSeconds(20)).until(() -> waitingTransactions(observer) == 1);
                statement.executeQuery("SELECT id FROM shipping_address WHERE id = " + current + " FOR UPDATE").close();
                rival.rollback();

                assertThat(request.get(30, TimeUnit.SECONDS)).isEqualTo(200);
            }
        }
        assertThat(deadlocks()).isGreaterThan(before);
        assertOneDefaultAmong(m, 2);
        assertThat(isDefault(chosen)).isTrue();
    }

    /** With the opposite order a retry would run inside the transaction that the deadlock has already rolled back. */
    @Test
    void retryWrapsTheTransaction() {
        List<String> advice = Arrays.stream(((Advised) service).getAdvisors())
                .map(advisor -> advisor.getAdvice().getClass().getSimpleName()).toList();
        assertThat(advice).containsSubsequence("AnnotationAwareRetryOperationsInterceptor", "TransactionInterceptor");
    }

    private static long deadlocks() throws Exception {
        try (Connection root = rootConnection(); var statement = root.createStatement(); var result = statement.executeQuery(
                "SELECT COUNT FROM information_schema.INNODB_METRICS WHERE NAME = 'lock_deadlocks'")) {
            result.next();
            return result.getLong(1);
        }
    }

    private List<Integer> releaseTogetherFromIndexTail(List<Callable<Integer>> requests) throws Exception {
        // No row matches, so this holds only the gap after the last index entry. Gap locks do not conflict with each
        // other; they only make inserts wait. That is exactly the state in which the requests used to deadlock.
        return releaseTogether("SELECT id FROM shipping_address FORCE INDEX (idx_shipping_address_member) "
                + "WHERE member_id = " + Long.MAX_VALUE + " FOR UPDATE", requests);
    }

    private List<Integer> releaseTogetherFromMemberRow(TestMember m, List<Callable<Integer>> requests) throws Exception {
        return releaseTogether("SELECT id FROM member WHERE id = " + m.id() + " FOR UPDATE", requests);
    }

    private List<Integer> releaseTogether(String lockSql, List<Callable<Integer>> requests) throws Exception {
        try (Connection blocker = rootConnection(); Connection observer = rootConnection()) {
            blocker.setAutoCommit(false);
            try (var statement = blocker.createStatement()) {
                statement.executeQuery(lockSql).close();
            }
            List<Future<Integer>> running = new ArrayList<>();
            try {
                for (Callable<Integer> request : requests) running.add(pool.submit(request));
                // InnoDB may already have killed a request as a deadlock victim; it is then done instead of waiting.
                await().atMost(Duration.ofSeconds(20)).until(() ->
                        waitingTransactions(observer) + running.stream().filter(Future::isDone).count()
                                >= requests.size());
            } finally {
                blocker.rollback();
            }
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> request : running) statuses.add(request.get(30, TimeUnit.SECONDS));
            return statuses;
        }
    }

    /** Any wait counts: a request may queue behind another request instead of behind the blocker itself. */
    private static int waitingTransactions(Connection observer) throws Exception {
        try (var statement = observer.createStatement(); var result = statement.executeQuery(
                "SELECT COUNT(DISTINCT REQUESTING_ENGINE_TRANSACTION_ID) FROM performance_schema.data_lock_waits")) {
            result.next();
            return result.getInt(1);
        }
    }

    private static Connection rootConnection() throws Exception {
        return DriverManager.getConnection(MYSQL.getJdbcUrl(), "root", MYSQL.getPassword());
    }

    private TestMember member() {
        String email = "addr-" + UUID.randomUUID() + "@example.com";
        jdbc.update("INSERT INTO member (email, password_hash) VALUES (?, 'x')", email);
        long id = jdbc.queryForObject("SELECT id FROM member WHERE email = ?", Long.class, email);
        members.add(id);
        return new TestMember(id, jwt.generateToken(email, Member.Role.BUYER));
    }

    private long seedAddress(TestMember m, boolean isDefault) {
        jdbc.update("""
                INSERT INTO shipping_address(member_id, label, receiver_name, phone, address, is_default)
                VALUES (?, 'seed', '王小明', '0912345678', '測試路 1 號', ?)
                """, m.id(), isDefault);
        return jdbc.queryForObject("SELECT MAX(id) FROM shipping_address WHERE member_id = ?", Long.class, m.id());
    }

    private int create(TestMember m, String label) throws Exception {
        return send(m, post("/api/member/addresses").contentType(MediaType.APPLICATION_JSON).content("""
                {"label":"%s","receiverName":"王小明","phone":"0912-345-678","postalCode":"100",
                 "address":"台北市中正區測試路 1 號","isDefault":true}""".formatted(label)));
    }

    private int send(TestMember m, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + m.token())).andReturn().getResponse().getStatus();
    }

    private boolean isDefault(long addressId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT is_default FROM shipping_address WHERE id = ?", Boolean.class, addressId));
    }

    private void assertOneDefaultAmong(TestMember m, int total) {
        assertThat(jdbc.queryForMap("""
                SELECT COUNT(*) AS total, CAST(SUM(is_default) AS SIGNED) AS defaults
                FROM shipping_address WHERE member_id = ?
                """, m.id())).containsEntry("total", (long) total).containsEntry("defaults", 1L);
    }
}
