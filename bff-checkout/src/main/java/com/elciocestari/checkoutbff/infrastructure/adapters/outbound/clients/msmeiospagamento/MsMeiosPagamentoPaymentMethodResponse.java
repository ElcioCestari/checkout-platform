package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.clients.msmeiospagamento;

/**
 * One item of the HTTP contract of {@code GET /payment-methods} in ms-meios-pagamento.
 * Owned by the BFF; never shared with the service.
 */
public record MsMeiosPagamentoPaymentMethodResponse(String name, String type) {
}
