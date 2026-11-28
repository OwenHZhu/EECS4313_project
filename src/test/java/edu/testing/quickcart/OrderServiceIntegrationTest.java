package edu.testing.quickcart;

import edu.testing.quickcart.model.*;
import edu.testing.quickcart.service.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Integration tests: REAL PricingService + REAL OrderService + fake inventory.
 * Only the external payment gateway is a test double (it is a network boundary).
 *
 * Focus: the quote -> payment handoff. A mocked PricingService cannot show that
 * the amount charged is the amount the real pricing logic quoted.
 *
 * These tests deliberately compare against the quote produced by a SECOND real
 * PricingService call rather than hard-coded dollar values, so they stay about the
 * ordering/pricing INTERACTION and do not duplicate (or depend on) pricing-rule tests,
 * which are covered separately.
 */
class OrderServiceIntegrationTest {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 26);
    private static final String CUSTOMER = "cust-42";

    private PricingService pricing;
    private PaymentGateway payment;
    private FakeInventoryService inventory;
    private OrderService service;

    @BeforeEach
    void setUp() {
        pricing = new PricingService();
        payment = mock(PaymentGateway.class);
        inventory = new FakeInventoryService();
        service = new OrderService(pricing, inventory, payment);
        when(payment.authorize(any(), any())).thenReturn(true);
    }

    private static CartItem item(String id, String price, int qty) {
        return new CartItem(new Product(id, "Product " + id, new BigDecimal(price)), qty);
    }

    @Test
    @DisplayName("plain order: amount authorized equals the real quote total")
    void plainOrderChargesQuotedTotal() {
        inventory.withStock("A", 50);
        List<CartItem> items = List.of(item("A", "20.00", 3));

        OrderResult result = service.placeOrder(CUSTOMER, items, CustomerTier.STANDARD, null, "ON", DATE);

        OrderQuote expected = pricing.quote(items, CustomerTier.STANDARD, null, "ON", DATE);
        ArgumentCaptor<BigDecimal> amount = ArgumentCaptor.forClass(BigDecimal.class);
        verify(payment).authorize(eq(CUSTOMER), amount.capture()); //T9
        assertEquals(expected.total(), amount.getValue());
        assertEquals(expected, result.quote());
        assertEquals(OrderResult.Status.ACCEPTED, result.status());
    }

    @Test
    @DisplayName("bulk + GOLD + coupon, multi-item: charged amount still equals the real quote total")
    void discountedMultiItemOrderChargesQuotedTotal() {
        inventory.withStock("A", 50).withStock("B", 50);
        List<CartItem> items = List.of(item("A", "20.00", 12), item("B", "7.50", 2));
        Coupon coupon = new Coupon("SAVE5", new BigDecimal("5.00"),
                LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1));

        OrderResult result = service.placeOrder(CUSTOMER, items, CustomerTier.GOLD, coupon, "BC", DATE);

        OrderQuote expected = pricing.quote(items, CustomerTier.GOLD, coupon, "BC", DATE);
        verify(payment).authorize(CUSTOMER, expected.total()); //T9
        assertEquals(expected, result.quote());
        assertEquals(Map.of("A", 38, "B", 48), inventory.snapshot());
    }

    @Test
    @DisplayName("exact-stock order end to end is accepted (spec Ordering 1)")
    void exactStockOrderIsAccepted() {
        inventory.withStock("A", 3);

        OrderResult result = service.placeOrder(CUSTOMER, List.of(item("A", "20.00", 3)),
                CustomerTier.STANDARD, null, "ON", DATE);

        assertEquals(OrderResult.Status.ACCEPTED, result.status());
        assertEquals(0, inventory.available("A"));
    }

    @Test
    @DisplayName("declined payment end to end: quote computed, money requested, stock untouched")
    void declinedPaymentEndToEnd() {
        inventory.withStock("A", 50);
        Map<String, Integer> initial = inventory.snapshot();
        when(payment.authorize(any(), any())).thenReturn(false);

        OrderResult result = service.placeOrder(CUSTOMER, List.of(item("A", "20.00", 3)),
                CustomerTier.STANDARD, null, "ON", DATE);

        assertEquals(OrderResult.Status.PAYMENT_DECLINED, result.status());
        assertEquals(initial, inventory.snapshot()); //T7
        assertTrue(inventory.reservations().isEmpty());
    }

    @Test
    @DisplayName("out of stock end to end: payment never attempted, stock untouched")
    void outOfStockEndToEnd() {
        inventory.withStock("A", 50).withStock("B", 1);
        Map<String, Integer> initial = inventory.snapshot();

        OrderResult result = service.placeOrder(CUSTOMER,
                List.of(item("A", "20.00", 3), item("B", "5.00", 2)),
                CustomerTier.STANDARD, null, "ON", DATE);

        assertEquals(OrderResult.Status.OUT_OF_STOCK, result.status());
        verify(payment, never()).authorize(any(), any());
        assertEquals(initial, inventory.snapshot());
        assertTrue(inventory.reservations().isEmpty());
    }

    @Test
    @DisplayName("empty cart: real pricing rejects it before payment or inventory are touched")
    void emptyCartHasNoSideEffects() {
        inventory.withStock("A", 50);
        Map<String, Integer> initial = inventory.snapshot();

        assertThrows(IllegalArgumentException.class, () ->
                service.placeOrder(CUSTOMER, List.of(), CustomerTier.STANDARD, null, "ON", DATE));

        verifyNoInteractions(payment); //T10
        assertEquals(initial, inventory.snapshot());
    }

    @Test
    @DisplayName("unsupported province: rejected before payment or inventory are touched")
    void unsupportedProvinceHasNoSideEffects() {
        inventory.withStock("A", 50);
        Map<String, Integer> initial = inventory.snapshot();

        assertThrows(IllegalArgumentException.class, () ->
                service.placeOrder(CUSTOMER, List.of(item("A", "20.00", 1)),
                        CustomerTier.STANDARD, null, "QC", DATE));

        verifyNoInteractions(payment); //T10
        assertEquals(initial, inventory.snapshot());
    }
}
