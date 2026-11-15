package com.elciocestari.msmeiospagamento.entity;

/**
 * Representação interna de um meio de pagamento aceito pela plataforma.
 * Não é exposta diretamente na API: o contrato HTTP é {@code PaymentMethodResponse}.
 * <p>
 * Garante as invariantes do meio de pagamento: nome e tipo são obrigatórios.
 */
public record PaymentMethod(String name, PaymentMethodType type) {
    public PaymentMethod {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name is required");
        }
        if (type == null) {
            throw new IllegalArgumentException("type is required");
        }
    }
}
