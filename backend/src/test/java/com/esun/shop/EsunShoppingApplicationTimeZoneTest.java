package com.esun.shop;

import org.junit.jupiter.api.Test;

import java.util.TimeZone;

import static org.assertj.core.api.Assertions.assertThat;

class EsunShoppingApplicationTimeZoneTest {
    @Test
    void startupPinsTheDefaultZoneToTaipeiWhateverTheHostOrJvmOptionSays() {
        TimeZone original = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
            EsunShoppingApplication.applyDefaultTimeZone();
            assertThat(TimeZone.getDefault().getID()).isEqualTo("Asia/Taipei");
        } finally {
            TimeZone.setDefault(original);
        }
    }
}
