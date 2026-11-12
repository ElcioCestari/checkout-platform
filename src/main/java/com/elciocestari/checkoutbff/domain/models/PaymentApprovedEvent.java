package com.elciocestari.checkoutbff.domain.models;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentApprovedEvent(UUID cartId, BigDecimal amount, Instant approvedAt) {
}
