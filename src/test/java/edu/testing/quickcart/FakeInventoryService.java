package edu.testing.quickcart;

import edu.testing.quickcart.service.InventoryService;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Stateful in-memory fake (not a mock). Chosen so tests can assert
 * "inventory unchanged" as observable STATE, not just as call counts.
 *
 * Like a real inventory, reserve() refuses to go below zero, so a buggy
 * caller cannot silently drive stock negative.
 */
public class FakeInventoryService implements InventoryService {

    private final Map<String, Integer> stock = new LinkedHashMap<>();
    private final List<String> reservations = new ArrayList<>();

    public FakeInventoryService withStock(String productId, int quantity) {
        stock.put(productId, quantity);
        return this;
    }

    @Override
    public int available(String productId) {
        return stock.getOrDefault(productId, 0);
    }

    @Override
    public void reserve(String productId, int quantity) {
        int current = available(productId);
        if (quantity > current) {
            throw new IllegalStateException(
                    "cannot reserve " + quantity + " of " + productId + ", only " + current + " available");
        }
        stock.put(productId, current - quantity);
        reservations.add(productId + ":" + quantity);
    }

    /** Copy of current stock levels, safe to compare later. */
    public Map<String, Integer> snapshot() {
        return new LinkedHashMap<>(stock);
    }

    /** Every successful reserve call, in order, as "productId:quantity". */
    public List<String> reservations() {
        return List.copyOf(reservations);
    }
}
