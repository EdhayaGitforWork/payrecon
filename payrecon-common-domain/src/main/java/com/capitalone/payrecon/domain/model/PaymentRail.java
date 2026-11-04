package com.capitalone.payrecon.domain.model;

/**
 * Supported payment rails and settlement networks.
 */
public enum PaymentRail {
    STRIPE,
    ADYEN,
    VISA_BASE_II,
    MASTERCARD_IPM,
    ACH_NACHA,
    FEDNOW,
    TCH_RTP
}
