package edu.testing.quickcart;

import edu.testing.quickcart.infra.InMemoryInventory;
import edu.testing.quickcart.model.*;
import edu.testing.quickcart.service.*;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Property-based tests for the ordering rules.
 *
 * Instead of a handful of hand-picked carts, jqwik generates carts of 1-5 DISTINCT products
 * with random quantities, and stock set to (quantity + delta). Because delta is drawn from a
 * tiny range around zero, the generated space is concentrated on the "available vs quantity"
 * boundary, in combinations no one would write by hand (e.g. 5 items where only the 4th is short).
 *
 * PROPERTY 1 (sufficiency decides outcome):
 *   An order is OUT_OF_STOCK exactly when at least one item has available < quantity; in that
 *   case payment is never attempted and no stock changes. Otherwise the status is decided purely
 *   by the payment result.
 * PROPERTY 2 (decline is side-effect free):
 *   Whatever the cart and stock, a declined payment never changes inventory.
 * PROPERTY 3 (accept debits exactly):
 *   When stock is sufficient and payment is approved, each product's stock drops by exactly its
 *   quantity, and payment is authorized exactly once for the quoted total.
 *
 * Pricing is replaced by a fixed quote so the properties are about ORDERING only.
 */
class OrderServicePropertyTest {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 26);
    private static final OrderQuote QUOTE = new OrderQuote(
            new BigDecimal("10.00"), new BigDecimal("8.99"),
            new BigDecimal("2.47"), new BigDecimal("21.46"));

    // ---------- test doubles ----------

    private static PricingService fixedPricing() {
        return new PricingService() {
            @Override
            public OrderQuote quote(List<CartItem> items, CustomerTier tier, Coupon coupon,
                                    String province, LocalDate orderDate) {
                return QUOTE;
            }
        };
    }

    private static class RecordingGateway implements PaymentGateway {
        private final boolean approve;
        int calls = 0;
        BigDecimal lastAmount;

        RecordingGateway(boolean approve) {
            this.approve = approve;
        }

        @Override
        public boolean authorize(String customerId, BigDecimal amount) {
            calls++;
            lastAmount = amount;
            return approve;
        }
    }

    // ---------- scenario construction ----------

    private record Scenario(InventoryService inventory, List<CartItem> items,
                            Map<String, Integer> initialStock, List<Integer> quantities) {}

    /** Distinct products P0..Pn-1; stock = max(0, quantity + delta). */
    private static Scenario scenario(List<Integer> quantities, List<Integer> deltas) {
        int n = Math.min(quantities.size(), deltas.size());
        Map<String, Integer> stock = new HashMap<>();
        List<CartItem> items = new ArrayList<>();
        List<Integer> qtys = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            String id = "P" + i;
            int qty = quantities.get(i);
            stock.put(id, Math.max(0, qty + deltas.get(i)));
            items.add(new CartItem(new Product(id, "Product " + id, new BigDecimal("10.00")), qty));
            qtys.add(qty);
        }
        // real infra inventory, spied so reserve() calls can be verified
        return new Scenario(spy(new InMemoryInventory(stock)), items, Map.copyOf(stock), qtys);
    }

    private static Map<String, Integer> snapshot(Scenario s) {
        Map<String, Integer> now = new HashMap<>();
        s.initialStock().keySet().forEach(id -> now.put(id, s.inventory().available(id)));
        return now;
    }

    private static OrderResult place(OrderService service, List<CartItem> items) {
        return service.placeOrder("cust", items, CustomerTier.STANDARD, null, "ON", DATE);
    }

    // ---------- properties ----------

    @Property(tries = 500)
    void sufficiencyDecidesOutcome(
            @ForAll @Size(min = 1, max = 5) List<@IntRange(min = 1, max = 20) Integer> quantities,
            @ForAll @Size(min = 1, max = 5) List<@IntRange(min = -2, max = 2) Integer> deltas,
            @ForAll boolean approve) {

        Scenario s = scenario(quantities, deltas);
        RecordingGateway gateway = new RecordingGateway(approve);
        OrderService service = new OrderService(fixedPricing(), s.inventory(), gateway);

        boolean sufficient = true;
        for (int i = 0; i < s.items().size(); i++) {
            if (s.initialStock().get("P" + i) < s.quantities().get(i)) sufficient = false;
        }

        OrderResult result = place(service, s.items());

        if (!sufficient) {
            assertEquals(OrderResult.Status.OUT_OF_STOCK, result.status());
            assertEquals(0, gateway.calls, "payment must not be attempted when any item is short");
            assertEquals(s.initialStock(), snapshot(s), "stock must not change");
        } else {
            assertEquals(approve ? OrderResult.Status.ACCEPTED : OrderResult.Status.PAYMENT_DECLINED,
                    result.status());
        }
    }

    @Property(tries = 500)
    void declinedPaymentNeverChangesInventory(
            @ForAll @Size(min = 1, max = 5) List<@IntRange(min = 1, max = 20) Integer> quantities,
            @ForAll @Size(min = 1, max = 5) List<@IntRange(min = -2, max = 5) Integer> deltas) {

        Scenario s = scenario(quantities, deltas);
        OrderService service = new OrderService(fixedPricing(), s.inventory(), new RecordingGateway(false));

        place(service, s.items());

        assertEquals(s.initialStock(), snapshot(s));
        verify(s.inventory(), never()).reserve(anyString(), anyInt());
    }

    @Property(tries = 500)
    void acceptedOrderDebitsExactlyAndChargesQuotedTotal(
            @ForAll @Size(min = 1, max = 5) List<@IntRange(min = 1, max = 20) Integer> quantities,
            @ForAll @Size(min = 1, max = 5) List<@IntRange(min = 0, max = 3) Integer> surplus) {

        Scenario s = scenario(quantities, surplus); // surplus >= 0 => stock always sufficient
        RecordingGateway gateway = new RecordingGateway(true);
        OrderService service = new OrderService(fixedPricing(), s.inventory(), gateway);

        OrderResult result = place(service, s.items());

        assertEquals(OrderResult.Status.ACCEPTED, result.status());
        for (int i = 0; i < s.items().size(); i++) {
            String id = "P" + i;
            assertEquals(s.initialStock().get(id) - s.quantities().get(i), s.inventory().available(id),
                    "stock of " + id + " must drop by exactly the ordered quantity");
        }
        assertEquals(1, gateway.calls);
        assertEquals(QUOTE.total(), gateway.lastAmount);
    }
}
