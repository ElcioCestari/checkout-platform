package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.clients.mspayment;

import java.time.Instant;

/**
 * Fields of the ms-payment response used by the BFF. {@code status} is {@code APPROVED} or {@code DECLINED}.
 */
record MsPaymentPaymentResponse(String status, String lastDigits, String pixCode, Instant processedAt) {
}
