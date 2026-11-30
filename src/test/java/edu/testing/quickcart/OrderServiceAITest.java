package edu.testing.quickcart;

import edu.testing.quickcart.infra.InMemoryInventory;
import edu.testing.quickcart.model.CartItem;
import edu.testing.quickcart.model.CustomerTier;
import edu.testing.quickcart.model.OrderQuote;
import edu.testing.quickcart.model.Product;
import edu.testing.quickcart.service.InventoryService;
import edu.testing.quickcart.service.OrderResult;
import edu.testing.quickcart.service.OrderService;
import edu.testing.quickcart.service.PaymentGateway;
import edu.testing.quickcart.service.PricingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OrderServiceAITest {

    private PricingService pricingService;
    private InventoryService inventoryService;
    private PaymentGateway paymentGateway;
    private OrderService orderService;

    private static final LocalDate ORDER_DATE = LocalDate.of(2026, 6, 15);
    private static final String CUSTOMER_ID = "cust-101";

    @BeforeEach
    void setUp() {
        pricingService = mock(PricingService.class);
        inventoryService = mock(InventoryService.class);
        paymentGateway = mock(PaymentGateway.class);
        orderService = new OrderService(pricingService, inventoryService, paymentGateway);
    }

    @Test
    @DisplayName("Spec Ordering #1: Order requesting exact available inventory quantity is valid and accepted")
    void exactAvailableQuantityIsAccepted() {
        Product p = new Product("P1", "Laptop", new BigDecimal("1000.00"));
        List<CartItem> items = List.of(new CartItem(p, 5));
        OrderQuote quote = new OrderQuote(
                new BigDecimal("1000.00"), BigDecimal.ZERO, new BigDecimal("130.00"), new BigDecimal("1130.00"));

        when(pricingService.quote(items, CustomerTier.STANDARD, null, "ON", ORDER_DATE)).thenReturn(quote);
        when(inventoryService.available("P1")).thenReturn(5);
        when(paymentGateway.authorize(CUSTOMER_ID, new BigDecimal("1130.00"))).thenReturn(true);

        OrderResult result = orderService.placeOrder(
                CUSTOMER_ID, items, CustomerTier.STANDARD, null, "ON", ORDER_DATE);

        assertEquals(OrderResult.Status.ACCEPTED, result.status());
        assertEquals(quote, result.quote());
        verify(inventoryService).reserve("P1", 5);
    }

    @Test
    @DisplayName("Spec Ordering #2: Out of stock item aborts before payment and never modifies inventory")
    void outOfStockDoesNotAttemptPaymentOrReserveInventory() {
        Product p1 = new Product("P1", "Item 1", new BigDecimal("20.00"));
        Product p2 = new Product("P2", "Item 2", new BigDecimal("30.00"));
        List<CartItem> items = List.of(new CartItem(p1, 2), new CartItem(p2, 4));
        OrderQuote quote = new OrderQuote(
                new BigDecimal("160.00"), BigDecimal.ZERO, new BigDecimal("8.00"), new BigDecimal("168.00"));

        when(pricingService.quote(items, CustomerTier.STANDARD, null, "AB", ORDER_DATE)).thenReturn(quote);
        when(inventoryService.available("P1")).thenReturn(10); // sufficient
        when(inventoryService.available("P2")).thenReturn(3);  // insufficient (3 < 4)

        OrderResult result = orderService.placeOrder(
                CUSTOMER_ID, items, CustomerTier.STANDARD, null, "AB", ORDER_DATE);

        assertEquals(OrderResult.Status.OUT_OF_STOCK, result.status());
        assertEquals(quote, result.quote());
        verifyNoInteractions(paymentGateway);
        verify(inventoryService, never()).reserve(anyString(), anyInt());
    }

    @Test
    @DisplayName("Spec Ordering #3 & #4: Payment is authorized for quoted total BEFORE reserving inventory")
    void paymentAuthorizedBeforeInventoryReserved() {
        Product p1 = new Product("P1", "Chair", new BigDecimal("120.00"));
        Product p2 = new Product("P2", "Desk", new BigDecimal("250.00"));
        List<CartItem> items = List.of(new CartItem(p1, 2), new CartItem(p2, 1));
        OrderQuote quote = new OrderQuote(
                new BigDecimal("490.00"), BigDecimal.ZERO, new BigDecimal("58.80"), new BigDecimal("548.80"));

        when(pricingService.quote(items, CustomerTier.GOLD, null, "BC", ORDER_DATE)).thenReturn(quote);
        when(inventoryService.available("P1")).thenReturn(10);
        when(inventoryService.available("P2")).thenReturn(5);
        when(paymentGateway.authorize(CUSTOMER_ID, new BigDecimal("548.80"))).thenReturn(true);

        OrderResult result = orderService.placeOrder(
                CUSTOMER_ID, items, CustomerTier.GOLD, null, "BC", ORDER_DATE);

        assertEquals(OrderResult.Status.ACCEPTED, result.status());

        InOrder order = inOrder(paymentGateway, inventoryService);
        order.verify(paymentGateway).authorize(eq(CUSTOMER_ID), eq(new BigDecimal("548.80")));
        order.verify(inventoryService).reserve("P1", 2);
        order.verify(inventoryService).reserve("P2", 1);
    }

    @Test
    @DisplayName("Spec Ordering #4 & #5: Declined payment leaves inventory completely unchanged")
    void paymentDeclinedLeavesInventoryUnchanged() {
        Product p1 = new Product("P1", "Headphones", new BigDecimal("80.00"));
        Product p2 = new Product("P2", "Stand", new BigDecimal("25.00"));
        List<CartItem> items = List.of(new CartItem(p1, 1), new CartItem(p2, 2));
        OrderQuote quote = new OrderQuote(
                new BigDecimal("130.00"), BigDecimal.ZERO, new BigDecimal("16.90"), new BigDecimal("146.90"));

        when(pricingService.quote(items, CustomerTier.STANDARD, null, "ON", ORDER_DATE)).thenReturn(quote);
        when(inventoryService.available("P1")).thenReturn(4);
        when(inventoryService.available("P2")).thenReturn(6);
        when(paymentGateway.authorize(CUSTOMER_ID, new BigDecimal("146.90"))).thenReturn(false);

        OrderResult result = orderService.placeOrder(
                CUSTOMER_ID, items, CustomerTier.STANDARD, null, "ON", ORDER_DATE);

        assertEquals(OrderResult.Status.PAYMENT_DECLINED, result.status());
        assertEquals(quote, result.quote());
        verify(inventoryService, never()).reserve(anyString(), anyInt());
    }

    @Test
    @DisplayName("Integration with InMemoryInventory: Declined payment preserves initial stock counts")
    void inMemoryInventoryUnchangedWhenPaymentDeclined() {
        InMemoryInventory realInventory = new InMemoryInventory(Map.of("P1", 3, "P2", 2));
        OrderService serviceWithRealInventory = new OrderService(
                new PricingService(), realInventory, paymentGateway);

        Product p1 = new Product("P1", "Mouse", new BigDecimal("40.00"));
        Product p2 = new Product("P2", "Pad", new BigDecimal("15.00"));
        List<CartItem> items = List.of(new CartItem(p1, 3), new CartItem(p2, 1));

        when(paymentGateway.authorize(anyString(), any(BigDecimal.class))).thenReturn(false);

        OrderResult result = serviceWithRealInventory.placeOrder(
                CUSTOMER_ID, items, CustomerTier.STANDARD, null, "AB", ORDER_DATE);

        assertEquals(OrderResult.Status.PAYMENT_DECLINED, result.status());
        assertEquals(3, realInventory.available("P1"));
        assertEquals(2, realInventory.available("P2"));
    }
}