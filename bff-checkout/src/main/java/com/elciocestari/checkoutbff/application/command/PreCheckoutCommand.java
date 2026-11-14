package com.elciocestari.checkoutbff.application.command;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public record PreCheckoutCommand(List<String> productSlugs) {
    /**
     * Defensive, unmodifiable copy. Null elements are preserved on purpose so the use case
     * keeps reporting them as an invalid request instead of failing while building the command.
     */
    public PreCheckoutCommand {
        productSlugs = productSlugs == null ? null : Collections.unmodifiableList(new ArrayList<>(productSlugs));
    }
}
