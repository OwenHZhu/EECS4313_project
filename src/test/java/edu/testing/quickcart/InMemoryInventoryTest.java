package edu.testing.quickcart;

import edu.testing.quickcart.infra.InMemoryInventory;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

// Added after PIT: the reserve() boundary mutants survived because OrderService never reserves
// exactly the available stock (blocked by D1) or a non-positive quantity.
class InMemoryInventoryTest {

    private final InMemoryInventory inventory = new InMemoryInventory(Map.of("A", 3));

    @Test void reservingExactStockLeavesZero() {
        inventory.reserve("A", 3);
        assertEquals(0, inventory.available("A"));
    }

    @Test void reservingMoreThanStockIsRejectedAndStockUnchanged() {
        assertThrows(IllegalArgumentException.class, () -> inventory.reserve("A", 4));
        assertEquals(3, inventory.available("A"));
    }

    @Test void reservingZeroIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> inventory.reserve("A", 0));
        assertEquals(3, inventory.available("A"));
    }
}
