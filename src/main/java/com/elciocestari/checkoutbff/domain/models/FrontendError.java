package com.elciocestari.checkoutbff.domain.models;

public record FrontendError(
        String code,
        String title,
        String description,
        Button primaryButton,
        Button secondaryButton
) {
    public record Button(String label, String url) {
    }
}
