package edu.testing.quickcart;

import edu.testing.quickcart.infra.InMemoryInventory;
import edu.testing.quickcart.model.*;
import edu.testing.quickcart.service.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InOrder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for the ORDERING rules (spec "Ordering" 1-5).
 *
 * Test doubles and why:
 *  - PricingService : mocked, returns a fixed quote, so ordering tests are isolated from pricing logic.
 *  - PaymentGateway : mocked, so we can force approve/decline and verify the exact call.
 *  - InventoryService: the real InMemoryInventory (infra), wrapped in a Mockito spy so
 *                      "inventory unchanged" is asserted as state and reserve() calls can be verified.
 *                      A pure Mockito mock is used only for the call-ORDER test.
 *
 * NOTE: against the seeded implementation, the exact-stock and
 * reserve-before-authorize tests are EXPECTED TO FAIL (they expose defects).
 */
class OrderServiceTest {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 26);
    private static final String CUSTOMER = "cust-1";
    private static final OrderQuote QUOTE = new OrderQuote(
            new BigDecimal("10.00"), new BigDecimal("8.99"),
            new BigDecimal("2.47"), new BigDecimal("21.46"));

    private PricingService pricing;
    private PaymentGateway payment;
    private InventoryService inventory;
    private OrderService service;

    @BeforeEach
    void setUp() {
        pricing = mock(PricingService.class);
        payment = mock(PaymentGateway.class);
        stock(Map.of());
        when(pricing.quote(any(), any(), any(), any(), any())).thenReturn(QUOTE);
        when(payment.authorize(any(), any())).thenReturn(true);
    }

    // ---------- helpers ----------

    /** Fresh real inventory with the given stock, and a service wired to it. */
    private Map<String, Integer> stock(Map<String, Integer> initial) {
        inventory = spy(new InMemoryInventory(initial));
        service = new OrderService(pricing, inventory, payment);
        return initial;
    }

    private Map<String, Integer> snapshot(Map<String, Integer> ids) {
        return ids.keySet().stream().collect(Collectors.toMap(id -> id, inventory::available));
    }

    private static CartItem item(String id, int qty) {
        return new CartItem(new Product(id, "Product " + id, new BigDecimal("10.00")), qty);
    }

    private OrderResult place(List<CartItem> items) {
        return service.placeOrder(CUSTOMER, items, CustomerTier.STANDARD, null, "ON", DATE);
    }

    private void assertNoSideEffects(Map<String, Integer> initialStock) {
        assertEquals(initialStock, snapshot(initialStock), "inventory must be unchanged");
        verify(inventory, never()).reserve(anyString(), anyInt()); // no reserve() may have happened
    }

    // =====================================================================
    // Ordering rule 1: sufficient inventory, boundary at exactly-available
    // =====================================================================
    @Nested
    @DisplayName("Rule 1: stock boundary (BVT on available vs quantity)")
    class StockBoundary {

        @ParameterizedTest(name = "qty={0}, available={1} -> {2}")
        @CsvSource({
                // qty=1 also covers the natural "available = 0" out-of-stock case
                "1, 0, OUT_OF_STOCK", //T4
                "1, 1, ACCEPTED", //T4
                "1, 2, ACCEPTED",
                "5, 4, OUT_OF_STOCK", //T1
                "5, 5, ACCEPTED", //T2
                "5, 6, ACCEPTED", //T3
                "10, 9, OUT_OF_STOCK",
                "10, 10, ACCEPTED",
                "10, 11, ACCEPTED"
        })
        void statusFollowsStockBoundary(int qty, int available, OrderResult.Status expected) {
            Map<String, Integer> initial = stock(Map.of("P1", available));

            OrderResult result = place(List.of(item("P1", qty)));

            assertEquals(expected, result.status());
            if (expected == OrderResult.Status.ACCEPTED) {
                assertEquals(available - qty, inventory.available("P1"));
                verify(payment, times(1)).authorize(any(), any());
            } else {
                assertNoSideEffects(initial);
                verify(payment, never()).authorize(any(), any());
            }
        }

        @Test
        @DisplayName("product unknown to inventory behaves as zero stock")
        void unknownProductIsOutOfStock() {
            OrderResult result = place(List.of(item("GHOST", 1)));

            assertEquals(OrderResult.Status.OUT_OF_STOCK, result.status());
            verify(payment, never()).authorize(any(), any());
        }
    }

    // =====================================================================
    // Ordering rules 1-2 with several items: "ANY item out of stock"
    // =====================================================================
    @Nested
    @DisplayName("Rule 2: multi-item carts (A needs 3, B needs 4)")
    class MultiItem {

        @ParameterizedTest(name = "{3}: stockA={0}, stockB={1} -> {2}")
        @CsvSource({
                "10, 10, ACCEPTED,     all comfortably sufficient",
                "3,  4,  ACCEPTED,     both exactly sufficient",
                "2,  4,  OUT_OF_STOCK, only first item short",
                "3,  3,  OUT_OF_STOCK, only last item short (earlier items must NOT be reserved)",
                "2,  3,  OUT_OF_STOCK, both items short"
        })
        void anyShortItemBlocksWholeOrder(int stockA, int stockB, OrderResult.Status expected, String label) {
            Map<String, Integer> initial = stock(Map.of("A", stockA, "B", stockB));

            OrderResult result = place(List.of(item("A", 3), item("B", 4)));

            assertEquals(expected, result.status(), label);
            if (expected == OrderResult.Status.OUT_OF_STOCK) {
                assertNoSideEffects(initial); //T6
                verify(payment, never()).authorize(any(), any());
            } else {
                assertEquals(stockA - 3, inventory.available("A"));
                assertEquals(stockB - 4, inventory.available("B"));
            }
        }
    }

    // Ordering rules 3 and 5: payment outcome

    @Nested
    @DisplayName("Rules 3 and 5: payment outcome")
    class PaymentOutcome {

        @Test
        @DisplayName("declined payment -> PAYMENT_DECLINED and inventory unchanged")
        void declinedLeavesInventoryUnchanged() {
            Map<String, Integer> initial = stock(Map.of("A", 10, "B", 10));
            when(payment.authorize(any(), any())).thenReturn(false);

            OrderResult result = place(List.of(item("A", 3), item("B", 4)));

            assertEquals(OrderResult.Status.PAYMENT_DECLINED, result.status());
            assertNoSideEffects(initial);
            verify(payment, times(1)).authorize(any(), any()); //T7
        }

        // Added after PIT: the PAYMENT_DECLINED return had NO_COVERAGE because every decline test also
        // asserts stock and fails on D2. This checks the result alone, so it holds with or without D2.
        @Test
        @DisplayName("declined payment -> PAYMENT_DECLINED result carrying the quote (result only)")
        void declinedReturnsDeclinedResult() {
            stock(Map.of("A", 10));
            when(payment.authorize(any(), any())).thenReturn(false);

            OrderResult result = place(List.of(item("A", 3)));

            assertNotNull(result);
            assertEquals(OrderResult.Status.PAYMENT_DECLINED, result.status());
            assertSame(QUOTE, result.quote());
            verify(payment).authorize(CUSTOMER, QUOTE.total()); //T9
        }

        @Test
        @DisplayName("approved payment -> ACCEPTED and every item reserved with its exact quantity")
        void approvedReservesEveryItem() {
            Map<String, Integer> initial = stock(Map.of("A", 10, "B", 10));

            OrderResult result = place(List.of(item("A", 3), item("B", 4)));

            assertEquals(OrderResult.Status.ACCEPTED, result.status());
            assertEquals(Map.of("A", 7, "B", 6), snapshot(initial));
            InOrder reserves = inOrder(inventory);
            reserves.verify(inventory).reserve("A", 3);
            reserves.verify(inventory).reserve("B", 4);
            verify(inventory, times(2)).reserve(anyString(), anyInt());
        }

        @Test
        @DisplayName("authorize receives the customer id and the QUOTED total; result carries the quote")
        void authorizeGetsCustomerAndQuotedTotal() {
            stock(Map.of("A", 10));

            OrderResult result = place(List.of(item("A", 1)));

            verify(payment).authorize(CUSTOMER, QUOTE.total()); //T9
            assertSame(QUOTE, result.quote());
        }
    }

    // =====================================================================
    // Ordering rule 4: reserve ONLY AFTER authorization succeeds
    // =====================================================================
    @Nested
    @DisplayName("Rule 4: reservation happens only after authorization")
    class Sequencing {

        @Test
        @DisplayName("state view: stock is still untouched at the moment authorize() runs")
        void stockUntouchedWhenPaymentIsAttempted() {
            Map<String, Integer> initial = stock(Map.of("A", 10));
            AtomicReference<Map<String, Integer>> stockAtAuthorize = new AtomicReference<>();
            when(payment.authorize(any(), any())).thenAnswer(inv -> {
                stockAtAuthorize.set(snapshot(initial));
                return true;
            });

            place(List.of(item("A", 3)));

            assertEquals(initial, stockAtAuthorize.get(), //T8
                    "inventory was already modified before payment was authorized");
        }

        @Test
        @DisplayName("interaction view: authorize() is called before any reserve()")
        void authorizeBeforeReserve() {
            InventoryService mockInventory = mock(InventoryService.class);
            when(mockInventory.available("A")).thenReturn(10);
            when(mockInventory.available("B")).thenReturn(10);
            OrderService svc = new OrderService(pricing, mockInventory, payment);

            svc.placeOrder(CUSTOMER, List.of(item("A", 3), item("B", 4)),
                    CustomerTier.STANDARD, null, "ON", DATE);

            InOrder order = inOrder(payment, mockInventory);
            order.verify(payment).authorize(CUSTOMER, QUOTE.total()); //T8
            order.verify(mockInventory).reserve("A", 3);
            order.verify(mockInventory).reserve("B", 4);
        }

        @Test
        @DisplayName("interaction view: declined payment never triggers reserve()")
        void declinedNeverReserves() {
            InventoryService mockInventory = mock(InventoryService.class);
            when(mockInventory.available("A")).thenReturn(10);
            when(payment.authorize(any(), any())).thenReturn(false);
            OrderService svc = new OrderService(pricing, mockInventory, payment);

            svc.placeOrder(CUSTOMER, List.of(item("A", 3)), CustomerTier.STANDARD, null, "ON", DATE);

            verify(mockInventory, never()).reserve(anyString(), anyInt());
        }
    }

    // =====================================================================
    // Collaboration with PricingService and construction
    // =====================================================================
    @Nested
    @DisplayName("Collaboration and construction")
    class Collaboration {

        @Test
        @DisplayName("order inputs are passed to pricing unchanged")
        void passesAllArgumentsToPricing() {
            stock(Map.of("A", 10));
            List<CartItem> items = List.of(item("A", 2));
            Coupon coupon = new Coupon("SAVE5", new BigDecimal("5.00"),
                    LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1));

            service.placeOrder(CUSTOMER, items, CustomerTier.GOLD, coupon, "BC", DATE);

            verify(pricing).quote(items, CustomerTier.GOLD, coupon, "BC", DATE);
        }

        @Test
        @DisplayName("pricing failure propagates and nothing else is touched")
        void pricingFailureStopsOrder() {
            Map<String, Integer> initial = stock(Map.of("A", 10));
            when(pricing.quote(any(), any(), any(), any(), any()))
                    .thenThrow(new IllegalArgumentException("unsupported province: QC"));

            assertThrows(IllegalArgumentException.class, () -> place(List.of(item("A", 1))));

            verifyNoInteractions(payment); //T10
            assertNoSideEffects(initial);
        }

        @Test
        @DisplayName("constructor rejects null collaborators")
        void constructorRejectsNulls() {
            assertThrows(NullPointerException.class, () -> new OrderService(null, inventory, payment));
            assertThrows(NullPointerException.class, () -> new OrderService(pricing, null, payment));
            assertThrows(NullPointerException.class, () -> new OrderService(pricing, inventory, null));
        }
    }
}
