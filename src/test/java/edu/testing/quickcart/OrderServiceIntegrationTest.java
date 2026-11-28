package edu.testing.quickcart;

import edu.testing.quickcart.infra.InMemoryInventory;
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
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Integration tests: REAL PricingService + REAL OrderService + REAL InMemoryInventory (spied).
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
    private InventoryService inventory;
    private OrderService service;

    @BeforeEach
    void setUp() {
        pricing = new PricingService();
        payment = mock(PaymentGateway.class);
        when(payment.authorize(any(), any())).thenReturn(true);
    }

    /** Fresh real inventory with the given stock, and a service wired to it. */
    private Map<String, Integer> stock(Map<String, Integer> initial) {
        inventory = spy(new InMemoryInventory(initial));
        service = new OrderService(pricing, inventory, payment);
        return initial;
    }

    private Map<String, Integer> snapshot(Map<String, Integer> ids) {
        return ids.keySet().stream().collect(Collectors.toMap(id -> id, inventory::available));
    }

    private static CartItem item(String id, String price, int qty) {
        return new CartItem(new Product(id, "Product " + id, new BigDecimal(price)), qty);
    }

    @Test
    @DisplayName("plain order: amount authorized equals the real quote total")
    void plainOrderChargesQuotedTotal() {
        stock(Map.of("A", 50));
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
        Map<String, Integer> initial = stock(Map.of("A", 50, "B", 50));
        List<CartItem> items = List.of(item("A", "20.00", 12), item("B", "7.50", 2));
        Coupon coupon = new Coupon("SAVE5", new BigDecimal("5.00"),
                LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1));

        OrderResult result = service.placeOrder(CUSTOMER, items, CustomerTier.GOLD, coupon, "BC", DATE);

        OrderQuote expected = pricing.quote(items, CustomerTier.GOLD, coupon, "BC", DATE);
        verify(payment).authorize(CUSTOMER, expected.total()); //T9
        assertEquals(expected, result.quote());
        assertEquals(Map.of("A", 38, "B", 48), snapshot(initial));
    }

    @Test
    @DisplayName("exact-stock order end to end is accepted (spec Ordering 1)")
    void exactStockOrderIsAccepted() {
        stock(Map.of("A", 3));

        OrderResult result = service.placeOrder(CUSTOMER, List.of(item("A", "20.00", 3)),
                CustomerTier.STANDARD, null, "ON", DATE);

        assertEquals(OrderResult.Status.ACCEPTED, result.status());
        assertEquals(0, inventory.available("A"));
    }

    @Test
    @DisplayName("declined payment end to end: quote computed, money requested, stock untouched")
    void declinedPaymentEndToEnd() {
        Map<String, Integer> initial = stock(Map.of("A", 50));
        when(payment.authorize(any(), any())).thenReturn(false);

        OrderResult result = service.placeOrder(CUSTOMER, List.of(item("A", "20.00", 3)),
                CustomerTier.STANDARD, null, "ON", DATE);

        assertEquals(OrderResult.Status.PAYMENT_DECLINED, result.status());
        assertEquals(initial, snapshot(initial)); //T7
        verify(inventory, never()).reserve(anyString(), anyInt());
    }

    @Test
    @DisplayName("out of stock end to end: payment never attempted, stock untouched")
    void outOfStockEndToEnd() {
        Map<String, Integer> initial = stock(Map.of("A", 50, "B", 1));

        OrderResult result = service.placeOrder(CUSTOMER,
                List.of(item("A", "20.00", 3), item("B", "5.00", 2)),
                CustomerTier.STANDARD, null, "ON", DATE);

        assertEquals(OrderResult.Status.OUT_OF_STOCK, result.status());
        verify(payment, never()).authorize(any(), any());
        assertEquals(initial, snapshot(initial));
        verify(inventory, never()).reserve(anyString(), anyInt());
    }

    @Test
    @DisplayName("empty cart: real pricing rejects it before payment or inventory are touched")
    void emptyCartHasNoSideEffects() {
        Map<String, Integer> initial = stock(Map.of("A", 50));

        assertThrows(IllegalArgumentException.class, () ->
                service.placeOrder(CUSTOMER, List.of(), CustomerTier.STANDARD, null, "ON", DATE));

        verifyNoInteractions(payment); //T10
        assertEquals(initial, snapshot(initial));
    }

    @Test
    @DisplayName("unsupported province: rejected before payment or inventory are touched")
    void unsupportedProvinceHasNoSideEffects() {
        Map<String, Integer> initial = stock(Map.of("A", 50));

        assertThrows(IllegalArgumentException.class, () ->
                service.placeOrder(CUSTOMER, List.of(item("A", "20.00", 1)),
                        CustomerTier.STANDARD, null, "QC", DATE));

        verifyNoInteractions(payment); //T10
        assertEquals(initial, snapshot(initial));
    }
}
