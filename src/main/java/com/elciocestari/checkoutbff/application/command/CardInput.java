package com.elciocestari.checkoutbff.application.command;

/**
 * Raw card data received for a single checkout attempt. Lives only in memory during the
 * request and must never be stored or logged; {@link #toString()} is masked on purpose.
 */
public record CardInput(String holderName, String number, String expiry, String cvv) {
    @Override
    public String toString() {
        return "CardInput[holderName=***, number=***, expiry=***, cvv=***]";
    }
}
