package com.elciocestari.checkoutbff.domain.ports.inbound;

import com.elciocestari.checkoutbff.domain.models.Cart;
import java.util.List;

public interface PreCheckoutUseCase {
    Cart execute(List<String> productSlugs);
}
