package com.esun.shop.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * "Today" for the admin dashboard: the Asia/Taipei calendar day containing {@code now}. The database, JVM and JDBC all
 * use Asia/Taipei and the {@code DATETIME} columns hold the Taipei wall clock (docs/tasks/092), so the local values of
 * the bounds go to SQL as they are.
 */
public record DashboardWindow(OffsetDateTime from, OffsetDateTime to) {
    public static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Taipei");

    /** Half-open window {@code [from, to)}. */
    public static DashboardWindow today(Instant now) {
        ZonedDateTime start = LocalDate.ofInstant(now, BUSINESS_ZONE).atStartOfDay(BUSINESS_ZONE);
        return new DashboardWindow(start.toOffsetDateTime(), start.plusDays(1).toOffsetDateTime());
    }

    /** {@link #from} as the database stores it. */
    public LocalDateTime localFrom() {
        return from.toLocalDateTime();
    }

    /** {@link #to} as the database stores it. */
    public LocalDateTime localTo() {
        return to.toLocalDateTime();
    }
}
