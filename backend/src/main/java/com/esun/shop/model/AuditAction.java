package com.esun.shop.model;

/** Privileged operations that are written to the append-only audit log. */
public enum AuditAction {
    PRODUCT_CREATE("PRODUCT"),
    PRODUCT_UPDATE("PRODUCT"),
    PRODUCT_DELETE("PRODUCT"),
    PRODUCT_RESTOCK("PRODUCT"),
    PRODUCT_IMAGE_UPLOAD("PRODUCT"),
    ORDER_STATUS_CHANGE("ORDER"),
    REVIEW_VISIBILITY_CHANGE("REVIEW"),
    COUPON_CREATE("COUPON"),
    COUPON_UPDATE("COUPON"),
    MEMBER_ROLE_CHANGE("MEMBER"),
    MEMBER_DISABLE("MEMBER"),
    MEMBER_ENABLE("MEMBER"),
    /** Money events; the target is the merchant trade number and the actor is the provider callback or whoever cancelled. */
    PAYMENT_SUCCEEDED("PAYMENT"),
    PAYMENT_FAILED("PAYMENT"),
    PAYMENT_REFUND_REQUIRED("PAYMENT");

    private final String targetType;

    AuditAction(String targetType) {
        this.targetType = targetType;
    }

    public String targetType() {
        return targetType;
    }
}
