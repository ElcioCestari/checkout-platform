package com.elciocestari.checkoutbff.infrastructure.adapters.inbound.rest.dto;

import com.elciocestari.checkoutbff.domain.models.FrontendError;
import java.util.UUID;

public record ErrorResponse(String displayType, String errorCode, UUID cartId, FrontendError frontendError) {
}
