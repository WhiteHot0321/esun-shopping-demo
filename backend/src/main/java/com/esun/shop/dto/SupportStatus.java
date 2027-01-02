package com.esun.shop.dto;

/** Whether this deployment offers the support assistant; the frontend hides its entry point when it does not. */
public record SupportStatus(boolean enabled) {
}
