Using model Gemini-4-Hydrogen

You are testing a Java 17 project. Below is the specification and full source code.
Follow the specification only, if the code contradicts it, pick the specification's side 

Write 2 JUnit 5 test classes named PricingServiceAITest, and OrderServiceAITest in package edu.testing.quickcart. Mockito is available
Only junit-jupiter 5.11 and mockito-core 5 are on the classpath. mockito-junit-jupiter is NOT available,
# QuickCart Behavioural Specification

Students should treat this specification as authoritative. If implementation and specification disagree, the mismatch is a defect candidate.

## Pricing
1. Each line subtotal is `unit price × quantity`.
2. A **5% bulk discount** applies to a line when its quantity is **10 or more**.
3. A **GOLD** customer receives an additional **10% discount** on merchandise after any bulk discounts.
4. An active coupon is applied after bulk and GOLD discounts if discounted merchandise is at least **$50.00**. Coupon validity includes **both start and end dates**.
5. Discounted merchandise cannot become negative.
6. Shipping is **$8.99**, but is free when discounted merchandise is **$100.00 or more**.
7. Tax is applied to **discounted merchandise plus shipping**. Rates: ON 13%, BC 12%, AB 5%.
8. Tax is rounded to two decimal places using HALF_UP. The final total is merchandise + shipping + tax.

## Ordering
1. Every item must have sufficient inventory. An order requesting exactly the available quantity is valid.
2. If any item is out of stock, payment must not be attempted and inventory must not change.
3. If inventory is sufficient, payment authorization is attempted for the quoted total.
4. Inventory is reserved **only after payment authorization succeeds**.
5. If payment is declined, inventory must remain unchanged.

## Input constraints
- Cart must contain at least one item.
- Item quantity must be positive.
- Product price must be nonnegative.
- Supported tax provinces are ON, BC, and AB.


// src/main/java/edu/testing/quickcart/infra/InMemoryInventory.java
package edu.testing.quickcart.infra;
import edu.testing.quickcart.service.InventoryService;
import java.util.*;
public class InMemoryInventory implements InventoryService {
    private final Map<String,Integer> stock = new HashMap<>();
    public InMemoryInventory(Map<String,Integer> initial) { stock.putAll(initial); }
    public int available(String productId) { return stock.getOrDefault(productId, 0); }
    public void reserve(String productId, int quantity) {
        int current = available(productId);
        if (quantity <= 0 || current < quantity) throw new IllegalArgumentException("cannot reserve");
        stock.put(productId, current - quantity);
    }
}


// src/main/java/edu/testing/quickcart/model/CustomerTier.java 
package edu.testing.quickcart.model;
public enum CustomerTier { STANDARD, GOLD }

// src/main/java/edu/testing/quickcart/model/Product.java 
package edu.testing.quickcart.model;
import java.math.BigDecimal;
import java.util.Objects;
public record Product(String id, String name, BigDecimal unitPrice) {
    public Product {
        Objects.requireNonNull(id); Objects.requireNonNull(name); Objects.requireNonNull(unitPrice);
        if (id.isBlank() || name.isBlank()) throw new IllegalArgumentException("id/name must be nonblank");
        if (unitPrice.signum() < 0) throw new IllegalArgumentException("price must be nonnegative");
    }
}

// src/main/java/edu/testing/quickcart/model/CartItem.java
package edu.testing.quickcart.model;
import java.util.Objects;
public record CartItem(Product product, int quantity) {
    public CartItem {
        Objects.requireNonNull(product);
        if (quantity <= 0) throw new IllegalArgumentException("quantity must be positive");
    }
}

// src/main/java/edu/testing/quickcart/model/Coupon.java 
package edu.testing.quickcart.model;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
public record Coupon(String code, BigDecimal amountOff, LocalDate startDate, LocalDate endDate) {
    public Coupon {
        Objects.requireNonNull(code); Objects.requireNonNull(amountOff); Objects.requireNonNull(startDate); Objects.requireNonNull(endDate);
        if (code.isBlank()) throw new IllegalArgumentException("code must be nonblank");
        if (amountOff.signum() < 0) throw new IllegalArgumentException("amountOff must be nonnegative");
        if (endDate.isBefore(startDate)) throw new IllegalArgumentException("endDate before startDate");
    }
}

// src/main/java/edu/testing/quickcart/model/OrderQuote.java 
package edu.testing.quickcart.model;
import java.math.BigDecimal;
public record OrderQuote(BigDecimal merchandise, BigDecimal shipping, BigDecimal tax, BigDecimal total) {}

// src/main/java/edu/testing/quickcart/service/PricingService.java 
package edu.testing.quickcart.service;

import edu.testing.quickcart.model.*;
import java.math.*;
import java.time.LocalDate;
import java.util.*;

public class PricingService {
    private static final BigDecimal BULK_RATE = new BigDecimal("0.05");
    private static final BigDecimal GOLD_RATE = new BigDecimal("0.10");
    private static final BigDecimal SHIPPING = new BigDecimal("8.99");
    private static final BigDecimal FREE_SHIPPING_THRESHOLD = new BigDecimal("100.00");
    private static final BigDecimal COUPON_MINIMUM = new BigDecimal("50.00");

    public OrderQuote quote(List<CartItem> items, CustomerTier tier, Coupon coupon,
                            String province, LocalDate orderDate) {
        Objects.requireNonNull(items); Objects.requireNonNull(tier);
        Objects.requireNonNull(province); Objects.requireNonNull(orderDate);
        if (items.isEmpty()) throw new IllegalArgumentException("cart must not be empty");

        BigDecimal merchandise = BigDecimal.ZERO;
        for (CartItem item : items) {
            BigDecimal line = item.product().unitPrice().multiply(BigDecimal.valueOf(item.quantity()));
            if (item.quantity() > 10) { 
                line = line.multiply(BigDecimal.ONE.subtract(BULK_RATE));
            }
            merchandise = merchandise.add(line);
        }

        if (tier == CustomerTier.GOLD) {
            merchandise = merchandise.multiply(BigDecimal.ONE.subtract(GOLD_RATE));
        }

        if (coupon != null && isActive(coupon, orderDate)
                && merchandise.compareTo(COUPON_MINIMUM) >= 0) {
            merchandise = merchandise.subtract(coupon.amountOff());
            if (merchandise.signum() < 0) merchandise = BigDecimal.ZERO;
        }

        BigDecimal shipping = merchandise.compareTo(FREE_SHIPPING_THRESHOLD) > 0
                ? BigDecimal.ZERO : SHIPPING;  

        BigDecimal taxRate = taxRateFor(province);
        BigDecimal tax = merchandise.multiply(taxRate).setScale(2, RoundingMode.HALF_UP); 
        merchandise = merchandise.setScale(2, RoundingMode.HALF_UP);
        shipping = shipping.setScale(2, RoundingMode.HALF_UP);
        BigDecimal total = merchandise.add(shipping).add(tax).setScale(2, RoundingMode.HALF_UP);
        return new OrderQuote(merchandise, shipping, tax, total);
    }

    private boolean isActive(Coupon c, LocalDate d) {
        return d.isAfter(c.startDate()) && d.isBefore(c.endDate()); 
    }

    private BigDecimal taxRateFor(String province) {
        return switch (province.toUpperCase(Locale.ROOT)) {
            case "ON" -> new BigDecimal("0.13");
            case "BC" -> new BigDecimal("0.12");
            case "AB" -> new BigDecimal("0.05");
            default -> throw new IllegalArgumentException("unsupported province: " + province);
        };
    }
}

// src/main/java/edu/testing/quickcart/service/PaymentGateway.java 
package edu.testing.quickcart.service;
import java.math.BigDecimal;
public interface PaymentGateway {
    boolean authorize(String customerId, BigDecimal amount);
}


// src/main/java/edu/testing/quickcart/service/OrderService.java
package edu.testing.quickcart.service;

import edu.testing.quickcart.model.*;
import java.time.LocalDate;
import java.util.*;

public class OrderService {
    private final PricingService pricing;
    private final InventoryService inventory;
    private final PaymentGateway payment;

    public OrderService(PricingService pricing, InventoryService inventory, PaymentGateway payment) {
        this.pricing = Objects.requireNonNull(pricing);
        this.inventory = Objects.requireNonNull(inventory);
        this.payment = Objects.requireNonNull(payment);
    }

    public OrderResult placeOrder(String customerId, List<CartItem> items, CustomerTier tier,
                                  Coupon coupon, String province, LocalDate date) {
        OrderQuote quote = pricing.quote(items, tier, coupon, province, date);

        for (CartItem item : items) {
            if (inventory.available(item.product().id()) <= item.quantity()) { 
                return new OrderResult(OrderResult.Status.OUT_OF_STOCK, quote, "Insufficient stock");
            }
        }

       
        for (CartItem item : items) inventory.reserve(item.product().id(), item.quantity());

        boolean approved = payment.authorize(customerId, quote.total());
        if (!approved) {
            return new OrderResult(OrderResult.Status.PAYMENT_DECLINED, quote, "Payment declined");
        }
        return new OrderResult(OrderResult.Status.ACCEPTED, quote, "Accepted");
    }
}

// src/main/java/edu/testing/quickcart/service/OrderResult.java
package edu.testing.quickcart.service;
import edu.testing.quickcart.model.OrderQuote;
public record OrderResult(Status status, OrderQuote quote, String message) {
    public enum Status { ACCEPTED, OUT_OF_STOCK, PAYMENT_DECLINED }
}

// src/main/java/edu/testing/quickcart/service/InventoryService.java 
package edu.testing.quickcart.service;
public interface InventoryService {
    int available(String productId);
    void reserve(String productId, int quantity);
}