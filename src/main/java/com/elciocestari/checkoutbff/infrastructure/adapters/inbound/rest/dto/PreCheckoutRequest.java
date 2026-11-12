package com.elciocestari.checkoutbff.infrastructure.adapters.inbound.rest.dto;

import java.util.List;

public record PreCheckoutRequest(List<ProductRequest> products) {
    public record ProductRequest(String slug) {
    }
}
