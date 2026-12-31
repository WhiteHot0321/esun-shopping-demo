package com.esun.shop;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.core.Ordered;
import org.springframework.retry.annotation.EnableRetry;

import java.util.TimeZone;

@SpringBootApplication
// Outside @Transactional (lowest precedence) when a method has both: every attempt needs its own transaction.
@EnableRetry(order = Ordered.LOWEST_PRECEDENCE - 1)
@org.springframework.scheduling.annotation.EnableScheduling
public class EsunShoppingApplication {
    /** Project convention (task 092): database, JVM and JDBC are all Asia/Taipei. */
    static final String TIME_ZONE = "Asia/Taipei";

    public static void main(String[] args) {
        applyDefaultTimeZone();
        SpringApplication.run(EsunShoppingApplication.class, args);
    }

    /**
     * Pins the JVM default zone before Spring, the logging system and the JDBC driver read it, so every way of
     * starting the backend (Compose image, {@code mvn spring-boot:run}, {@code java -jar}, an IDE) behaves the same
     * whatever zone the host or a {@code -Duser.timezone} option says. DB-default timestamps are the MySQL
     * {@code +08:00} clock; reading them with a different JVM zone shifts them again (UTC host: 8 h early).
     */
    static void applyDefaultTimeZone() {
        TimeZone.setDefault(TimeZone.getTimeZone(TIME_ZONE));
    }
}
