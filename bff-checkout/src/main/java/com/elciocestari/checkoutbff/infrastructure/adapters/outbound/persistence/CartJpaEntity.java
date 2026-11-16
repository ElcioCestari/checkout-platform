package com.elciocestari.checkoutbff.infrastructure.adapters.outbound.persistence;

import com.elciocestari.checkoutbff.domain.models.Cart;
import com.elciocestari.checkoutbff.domain.models.CartStatus;
import com.elciocestari.checkoutbff.domain.models.PaymentMethod;
import com.elciocestari.checkoutbff.domain.models.PaymentMethodType;
import com.elciocestari.checkoutbff.domain.models.Product;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Mapping of the {@code cart} table and its two child tables. Persistence detail only: the use cases work with
 * the {@link Cart} record.
 * <p>
 * Products are a snapshot taken at pre-checkout (no link to ms-produtos, which owns another database), so the
 * checkout charges the price shown to the user. Both lists keep their order through the {@code position} column,
 * and the same product may appear more than once. Card data is never part of the cart.
 */
@Entity
@Table(name = "cart")
class CartJpaEntity {
    @Id
    @Column(name = "cart_id")
    private UUID cartId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CartStatus status;

    @Column(name = "payment_attempt_key")
    private UUID paymentAttemptKey;

    @ElementCollection
    @CollectionTable(name = "cart_product", joinColumns = @JoinColumn(name = "cart_id"))
    @OrderColumn(name = "position")
    private List<CartProduct> products = new ArrayList<>();

    @ElementCollection
    @CollectionTable(name = "cart_payment_method", joinColumns = @JoinColumn(name = "cart_id"))
    @OrderColumn(name = "position")
    private List<CartPaymentMethod> paymentMethods = new ArrayList<>();

    protected CartJpaEntity() {
        // required by JPA
    }

    static CartJpaEntity from(Cart cart) {
        CartJpaEntity entity = new CartJpaEntity();
        entity.cartId = cart.cartId();
        entity.status = cart.status();
        entity.paymentAttemptKey = cart.paymentAttemptKey();
        cart.products().forEach(product -> entity.products.add(new CartProduct(
                product.slug(), product.name(), product.description(), product.price(), product.currency()
        )));
        cart.paymentMethods().forEach(method -> entity.paymentMethods.add(
                new CartPaymentMethod(method.name(), method.type())
        ));
        return entity;
    }

    Cart toDomain() {
        return new Cart(
                cartId,
                products.stream()
                        .map(product -> new Product(
                                product.slug, product.name, product.description, product.price, product.currency
                        ))
                        .toList(),
                paymentMethods.stream()
                        .map(method -> new PaymentMethod(method.name, method.type))
                        .toList(),
                status,
                paymentAttemptKey
        );
    }

    @Embeddable
    static class CartProduct {
        @Column(nullable = false)
        private String slug;
        @Column(nullable = false)
        private String name;
        private String description;
        @Column(nullable = false)
        private BigDecimal price;
        @Column(nullable = false)
        private String currency;

        protected CartProduct() {
            // required by JPA
        }

        CartProduct(String slug, String name, String description, BigDecimal price, String currency) {
            this.slug = slug;
            this.name = name;
            this.description = description;
            this.price = price;
            this.currency = currency;
        }
    }

    @Embeddable
    static class CartPaymentMethod {
        @Column(nullable = false)
        private String name;
        @Enumerated(EnumType.STRING)
        @Column(nullable = false)
        private PaymentMethodType type;

        protected CartPaymentMethod() {
            // required by JPA
        }

        CartPaymentMethod(String name, PaymentMethodType type) {
            this.name = name;
            this.type = type;
        }
    }
}
