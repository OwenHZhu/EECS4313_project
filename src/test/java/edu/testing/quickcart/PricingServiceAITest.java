package edu.testing.quickcart;

import edu.testing.quickcart.model.CartItem;
import edu.testing.quickcart.model.Coupon;
import edu.testing.quickcart.model.CustomerTier;
import edu.testing.quickcart.model.OrderQuote;
import edu.testing.quickcart.model.Product;
import edu.testing.quickcart.service.PricingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PricingServiceAITest {

    private PricingService pricingService;
    private static final LocalDate BASE_DATE = LocalDate.of(2026, 6, 15);

    @BeforeEach
    void setUp() {
        pricingService = new PricingService();
    }

    // --- Line Subtotal & Bulk Discount ---

    @Test
    @DisplayName("Standard customer below bulk threshold pays unit price * quantity + shipping + tax")
    void singleItemBelowBulkThreshold() {
        Product p = new Product("P1", "Notebook", new BigDecimal("10.00"));
        List<CartItem> items = List.of(new CartItem(p, 9));

        // Merchandise = 90.00, Shipping = 8.99
        // Tax (AB 5% on 98.99) = 4.9495 -> 4.95
        // Total = 90.00 + 8.99 + 4.95 = 103.94
        OrderQuote quote = pricingService.quote(items, CustomerTier.STANDARD, null, "AB", BASE_DATE);

        assertEquals(new BigDecimal("90.00"), quote.merchandise());
        assertEquals(new BigDecimal("8.99"), quote.shipping());
        assertEquals(new BigDecimal("4.95"), quote.tax());
        assertEquals(new BigDecimal("103.94"), quote.total());
    }

    @Test
    @DisplayName("Spec Pricing #2: 5% bulk discount applies when quantity is exactly 10")
    void bulkDiscountAppliesAtExactBoundaryOfTen() {
        Product p = new Product("P1", "Pen", new BigDecimal("8.00"));
        List<CartItem> items = List.of(new CartItem(p, 10));

        // Line = 80.00 * 0.95 = 76.00; Shipping = 8.99
        // Tax (AB 5% on 84.99) = 4.2495 -> 4.25
        // Total = 76.00 + 8.99 + 4.25 = 89.24
        OrderQuote quote = pricingService.quote(items, CustomerTier.STANDARD, null, "AB", BASE_DATE);

        assertEquals(new BigDecimal("76.00"), quote.merchandise());
        assertEquals(new BigDecimal("8.99"), quote.shipping());
        assertEquals(new BigDecimal("4.25"), quote.tax());
        assertEquals(new BigDecimal("89.24"), quote.total());
    }

    @Test
    @DisplayName("Bulk discount applies per line independently, not across combined cart quantity")
    void bulkDiscountEvaluatedPerLineItem() {
        Product p1 = new Product("P1", "Item A", new BigDecimal("10.00"));
        Product p2 = new Product("P2", "Item B", new BigDecimal("20.00"));
        List<CartItem> items = List.of(
                new CartItem(p1, 10), // 100.00 * 0.95 = 95.00
                new CartItem(p2, 2)   // 40.00 (no bulk discount)
        );

        // Merchandise = 135.00 (>= 100.00 -> free shipping)
        // Tax (AB 5% on 135.00) = 6.75
        OrderQuote quote = pricingService.quote(items, CustomerTier.STANDARD, null, "AB", BASE_DATE);

        assertEquals(new BigDecimal("135.00"), quote.merchandise());
        assertEquals(new BigDecimal("0.00"), quote.shipping());
        assertEquals(new BigDecimal("6.75"), quote.tax());
        assertEquals(new BigDecimal("141.75"), quote.total());
    }

    // --- GOLD Customer Discount ---

    @Test
    @DisplayName("Spec Pricing #3: GOLD customer receives 10% discount after bulk discounts")
    void goldDiscountAppliedAfterBulkDiscount() {
        Product p = new Product("P1", "Keyboard", new BigDecimal("10.00"));
        List<CartItem> items = List.of(new CartItem(p, 10));

        // After 5% bulk: 95.00
        // After 10% GOLD: 95.00 * 0.90 = 85.50
        // Shipping = 8.99
        // Tax (AB 5% on 94.49) = 4.7245 -> 4.72
        // Total = 85.50 + 8.99 + 4.72 = 99.21
        OrderQuote quote = pricingService.quote(items, CustomerTier.GOLD, null, "AB", BASE_DATE);

        assertEquals(new BigDecimal("85.50"), quote.merchandise());
        assertEquals(new BigDecimal("8.99"), quote.shipping());
        assertEquals(new BigDecimal("4.72"), quote.tax());
        assertEquals(new BigDecimal("99.21"), quote.total());
    }

    // --- Coupons & Date Boundaries ---

    @Test
    @DisplayName("Spec Pricing #4: Active coupon applies when discounted merchandise is at least $50.00")
    void activeCouponAppliedAtMinimumThreshold() {
        Product p = new Product("P1", "Mouse", new BigDecimal("50.00"));
        List<CartItem> items = List.of(new CartItem(p, 1));
        Coupon coupon = new Coupon("SAVE10", new BigDecimal("10.00"),
                BASE_DATE.minusDays(5), BASE_DATE.plusDays(5));

        // Merchandise = 50.00 - 10.00 = 40.00; Shipping = 8.99
        // Tax (AB 5% on 48.99) = 2.4495 -> 2.45
        // Total = 40.00 + 8.99 + 2.45 = 51.44
        OrderQuote quote = pricingService.quote(items, CustomerTier.STANDARD, coupon, "AB", BASE_DATE);

        assertEquals(new BigDecimal("40.00"), quote.merchandise());
        assertEquals(new BigDecimal("8.99"), quote.shipping());
        assertEquals(new BigDecimal("2.45"), quote.tax());
        assertEquals(new BigDecimal("51.44"), quote.total());
    }

    @Test
    @DisplayName("Spec Pricing #4: Coupon validity includes start date (inclusive)")
    void couponValidOnStartDate() {
        Product p = new Product("P1", "Monitor Stand", new BigDecimal("60.00"));
        List<CartItem> items = List.of(new CartItem(p, 1));
        Coupon coupon = new Coupon("STARTDAY", new BigDecimal("15.00"),
                BASE_DATE, BASE_DATE.plusDays(7));

        OrderQuote quote = pricingService.quote(items, CustomerTier.STANDARD, coupon, "AB", BASE_DATE);

        assertEquals(new BigDecimal("45.00"), quote.merchandise());
    }

    @Test
    @DisplayName("Spec Pricing #4: Coupon validity includes end date (inclusive)")
    void couponValidOnEndDate() {
        Product p = new Product("P1", "Monitor Stand", new BigDecimal("60.00"));
        List<CartItem> items = List.of(new CartItem(p, 1));
        Coupon coupon = new Coupon("ENDDAY", new BigDecimal("15.00"),
                BASE_DATE.minusDays(7), BASE_DATE);

        OrderQuote quote = pricingService.quote(items, CustomerTier.STANDARD, coupon, "AB", BASE_DATE);

        assertEquals(new BigDecimal("45.00"), quote.merchandise());
    }

    @Test
    @DisplayName("Expired or not-yet-active coupons are ignored")
    void inactiveCouponsIgnored() {
        Product p = new Product("P1", "Desk Lamp", new BigDecimal("60.00"));
        List<CartItem> items = List.of(new CartItem(p, 1));

        Coupon expired = new Coupon("OLD", new BigDecimal("10.00"),
                BASE_DATE.minusDays(10), BASE_DATE.minusDays(1));
        Coupon future = new Coupon("FUTURE", new BigDecimal("10.00"),
                BASE_DATE.plusDays(1), BASE_DATE.plusDays(10));

        assertEquals(new BigDecimal("60.00"),
                pricingService.quote(items, CustomerTier.STANDARD, expired, "AB", BASE_DATE).merchandise());
        assertEquals(new BigDecimal("60.00"),
                pricingService.quote(items, CustomerTier.STANDARD, future, "AB", BASE_DATE).merchandise());
    }

    @Test
    @DisplayName("Spec Pricing #4: Coupon does not apply if GOLD discount drops merchandise below $50.00")
    void couponSkippedWhenPostGoldMerchandiseBelowFifty() {
        Product p = new Product("P1", "Headset", new BigDecimal("55.00"));
        List<CartItem> items = List.of(new CartItem(p, 1));
        Coupon coupon = new Coupon("SAVE10", new BigDecimal("10.00"),
                BASE_DATE.minusDays(1), BASE_DATE.plusDays(1));

        // 55.00 * 0.90 (GOLD) = 49.50 (< 50.00 -> coupon must NOT apply)
        OrderQuote quote = pricingService.quote(items, CustomerTier.GOLD, coupon, "AB", BASE_DATE);

        assertEquals(new BigDecimal("49.50"), quote.merchandise());
    }

    @Test
    @DisplayName("Spec Pricing #5: Discounted merchandise cannot become negative")
    void discountedMerchandiseFlooredAtZero() {
        Product p = new Product("P1", "Webcam", new BigDecimal("60.00"));
        List<CartItem> items = List.of(new CartItem(p, 1));
        Coupon hugeCoupon = new Coupon("MEGA100", new BigDecimal("100.00"),
                BASE_DATE.minusDays(1), BASE_DATE.plusDays(1));

        // Merchandise floors at 0.00; Shipping = 8.99; Tax (AB 5% on 8.99) = 0.45
        OrderQuote quote = pricingService.quote(items, CustomerTier.STANDARD, hugeCoupon, "AB", BASE_DATE);

        assertEquals(new BigDecimal("0.00"), quote.merchandise());
        assertEquals(new BigDecimal("8.99"), quote.shipping());
        assertEquals(new BigDecimal("0.45"), quote.tax());
        assertEquals(new BigDecimal("9.44"), quote.total());
    }

    // --- Shipping Threshold ---

    @Test
    @DisplayName("Spec Pricing #6: Shipping is free when discounted merchandise is exactly $100.00")
    void freeShippingAtExactHundredThreshold() {
        Product p = new Product("P1", "SSD", new BigDecimal("100.00"));
        List<CartItem> items = List.of(new CartItem(p, 1));

        OrderQuote quote = pricingService.quote(items, CustomerTier.STANDARD, null, "AB", BASE_DATE);

        assertEquals(new BigDecimal("100.00"), quote.merchandise());
        assertEquals(new BigDecimal("0.00"), quote.shipping());
        assertEquals(new BigDecimal("5.00"), quote.tax());
        assertEquals(new BigDecimal("105.00"), quote.total());
    }

    @Test
    @DisplayName("Shipping is charged when coupon drops merchandise below $100.00")
    void shippingChargedWhenCouponDropsMerchandiseBelowHundred() {
        Product p = new Product("P1", "SSD", new BigDecimal("105.00"));
        List<CartItem> items = List.of(new CartItem(p, 1));
        Coupon coupon = new Coupon("TENOFF", new BigDecimal("10.00"),
                BASE_DATE.minusDays(1), BASE_DATE.plusDays(1));

        // Merchandise = 95.00 (< 100.00 -> shipping = 8.99)
        OrderQuote quote = pricingService.quote(items, CustomerTier.STANDARD, coupon, "AB", BASE_DATE);

        assertEquals(new BigDecimal("95.00"), quote.merchandise());
        assertEquals(new BigDecimal("8.99"), quote.shipping());
    }

    // --- Tax Rates & Taxable Base (Merchandise + Shipping) ---

    @ParameterizedTest
    @CsvSource({
            "ON, 0.13, 7.67, 66.66", // (50.00 + 8.99) * 0.13 = 7.6687 -> 7.67; total = 58.99 + 7.67 = 66.66
            "BC, 0.12, 7.08, 66.07", // (50.00 + 8.99) * 0.12 = 7.0788 -> 7.08; total = 58.99 + 7.08 = 66.07
            "AB, 0.05, 2.95, 61.94"  // (50.00 + 8.99) * 0.05 = 2.9495 -> 2.95; total = 58.99 + 2.95 = 61.94
    })
    @DisplayName("Spec Pricing #7 & #8: Tax applies to discounted merchandise + shipping using HALF_UP")
    void taxAppliesToMerchandisePlusShippingAcrossProvinces(String province, String rate,
                                                           String expectedTax, String expectedTotal) {
        Product p = new Product("P1", "Router", new BigDecimal("50.00"));
        List<CartItem> items = List.of(new CartItem(p, 1));

        OrderQuote quote = pricingService.quote(items, CustomerTier.STANDARD, null, province, BASE_DATE);

        assertEquals(new BigDecimal("50.00"), quote.merchandise());
        assertEquals(new BigDecimal("8.99"), quote.shipping());
        assertEquals(new BigDecimal(expectedTax), quote.tax());
        assertEquals(new BigDecimal(expectedTotal), quote.total());
    }

    @Test
    @DisplayName("Tax rounding uses HALF_UP at exact midpoint (.xx5)")
    void taxRoundingHalfUpMidpoint() {
        // Merchandise = 20.00, Shipping = 8.99 -> Subtotal = 28.99
        // AB 5%: 28.99 * 0.05 = 1.4495 -> 1.45
        // Test exact .xx5 midpoint: Merchandise = 1.01, Shipping = 8.99 -> Subtotal = 10.00
        // Use Merchandise = 1.11, Shipping = 8.99 -> Subtotal = 10.10 -> 10.10 * 0.05 = 0.505 -> 0.51 (HALF_UP)
        Product p = new Product("P1", "Cable", new BigDecimal("1.11"));
        List<CartItem> items = List.of(new CartItem(p, 1));

        OrderQuote quote = pricingService.quote(items, CustomerTier.STANDARD, null, "AB", BASE_DATE);

        assertEquals(new BigDecimal("0.51"), quote.tax());
        assertEquals(new BigDecimal("10.61"), quote.total());
    }

    @Test
    @DisplayName("Free product ($0.00) is valid per nonnegative price constraint")
    void zeroPriceProductAllowed() {
        Product freeSample = new Product("FREE1", "Sticker", BigDecimal.ZERO);
        List<CartItem> items = List.of(new CartItem(freeSample, 3));

        // Merchandise = 0.00, Shipping = 8.99, Tax (AB 5% on 8.99) = 0.45
        OrderQuote quote = pricingService.quote(items, CustomerTier.STANDARD, null, "AB", BASE_DATE);

        assertEquals(new BigDecimal("0.00"), quote.merchandise());
        assertEquals(new BigDecimal("8.99"), quote.shipping());
        assertEquals(new BigDecimal("0.45"), quote.tax());
        assertEquals(new BigDecimal("9.44"), quote.total());
    }

    // --- Input Constraints ---

    @Test
    @DisplayName("Input constraints: Empty cart, unsupported province, and invalid model inputs throw IllegalArgumentException")
    void invalidInputsThrowExceptions() {
        Product valid = new Product("P1", "Book", new BigDecimal("15.00"));
        List<CartItem> validCart = List.of(new CartItem(valid, 1));

        assertThrows(IllegalArgumentException.class,
                () -> pricingService.quote(List.of(), CustomerTier.STANDARD, null, "ON", BASE_DATE));
        assertThrows(IllegalArgumentException.class,
                () -> pricingService.quote(validCart, CustomerTier.STANDARD, null, "QC", BASE_DATE));
        assertThrows(IllegalArgumentException.class,
                () -> new Product("P2", "BadPrice", new BigDecimal("-0.01")));
        assertThrows(IllegalArgumentException.class,
                () -> new CartItem(valid, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new CartItem(valid, -2));
    }
}