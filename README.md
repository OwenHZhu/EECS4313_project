# QuickCart Software Testing Project — Starter Repository

This repository intentionally contains a small production codebase with imperfect behaviour. Your job is not to build a new application. Your job is to design, automate, evaluate, and communicate a defensible testing strategy.

## Technology
- Java 17+
- Maven
- JUnit 5
- Mockito
- jqwik (property-based testing)
- JaCoCo (coverage)
- PIT (mutation testing)

## Useful commands
- `mvn test`
- `mvn test jacoco:report`
- `mvn org.pitest:pitest-maven:mutationCoverage`

## Rules
- Treat PROJECT_SPECIFICATION.md as authoritative.
- Do not change production code merely to make a failing test pass.
- A behaviour-preserving refactor for testability is allowed only if clearly identified and justified.
- Add your own tests under `src/test/java`.
- Keep evidence needed for the final video/report in the repository.

# 4. Part A, B, and C
## Testing Strategy (Ordering Section)

## Characteristics and Blocks

| ID |           Characteristic           |                       Blocks                       |
|:--:|:----------------------------------:|:--------------------------------------------------:|
| OC1 | Stock vs. requested qty (per item) | available < qty, available == qty, available > qty |
| OC2 | Number of items                    | 1, 2+                                              |
| OC3 | Which item is short (multi-item)   | none, first only, last only, several               |
| OC4 | Payment outcome                    | approved, declined                                 |
| OC5 | Quote preconditions                | valid, invalid (empty cart, unsupported province)  |
| OC6 | Same product on two lines          | no, yes                                            |

## Decision table

| Rule | Stock sufficient (all items) |                  Payment approved                 |      Status      |             authorize called            |                   reserve called                   |
|:----:|:----------------------------:|:-------------------------------------------------:|:----------------:|:---------------------------------------:|:--------------------------------------------------:|
| R1   | No                           | n/a                                               | OUT_OF_STOCK     | never                                   | never                                              |
| R2   | Yes                          | Yes                                               | ACCEPTED         | once, with customerId and quote.total() | once per item, with the exact qty, after authorize |
| R3   | Yes                          | No                                                | PAYMENT_DECLINED | once                                    | never                                              |

## Methodology
Boundary value testing: use it for C1. The stock check is a relational comparison, so this is where off-by-one defects live.
All-combinations (ACoC) over BCC: the ordering space is tiny (stock outcome × payment outcome, which gives the three rules above).

Base choice would add nothing. Use ACoC on C1 × C4 at the boundary, and base choice only if you add C2, C3 and C6.
Interaction and state-based assertions: these are the main oracle, because the rules are about side effects.
Use Mockito InOrder to verify that authorize comes before reserve.
Use verify(inventory, never()).reserve(...) for R1 and R3. Don't use verifyNoInteractions, because available() is a legitimate query.

### Test doubles:
- Payment is stubbed or mocked to force a decline and verify amount.
- Inventory is best as a stateful in-memory fake. It lets us assert "inventory unchanged" as state, not just call counts. We can also make the payment stub snapshot the fake's stock when authorize is called, which shows directly whether reservation happened before payment.
- Pricing can be mocked to return a fixed OrderQuote, which isolates our ordering tests from the pricing work done by our partner. PricingService is a non-final class, so Mockito can mock it.
- InMemoryInventory is spied, one per test to make the "reserve on decline or out-of-stoc" check explicit.
### Integration test:
- Use real PricingService + OrderService + the fake inventory and a stub payment. Assert that the amount sent to payment equals the real quote total. This tests the quote-to-payment handoff, which a mocked pricing service can't.
### Property-based candidates (jqwik):
- For any stock/qty pair, OUT_OF_STOCK holds iff available < qty, and no reserve occurs.
- For any declined payment, inventory is unchanged.

## Concrete test cases

| Test |                Setup               |                      Expected                     |
|:----:|:----------------------------------:|:-------------------------------------------------:|
| T1   | qty 5, available 4                 | OUT_OF_STOCK, no authorize, no reserve            |
| T2   | qty 5, available 5                 | ACCEPTED, reserve(5)                              |
| T3   | qty 5, available 6                 | ACCEPTED                                          |
| T4   | qty 1, available 0 and 1           | OUT_OF_STOCK, then ACCEPTED                       |
| T5   | two items, first short             | OUT_OF_STOCK, no reserve                          |
| T6   | two items, last short              | OUT_OF_STOCK, no reserve on the first item either |
| T7   | sufficient stock, declined         | PAYMENT_DECLINED, stock unchanged                 |
| T8   | sufficient stock, approved         | InOrder: authorize, then reserve                  |
| T9   | authorize arguments                | customerId and quote.total() match                |
| T10  | empty cart or unsupported province | exception, no inventory or payment calls          |





## Testing Strategy (Pricing Section)


Characteristics
- C1: is a line Bulk?
    - b1: 1 <= line quantity < 10
    - b2: line quantity >= 10
- C2: does customer have GOLD?
    - b1: tier == CustomerTier.GOLD
    - b2: tier == CustomerTier.STANDARD
- C3: is coupon active in regards to date?
    - b1: start date <= order date <= end date
    - b2: order date before start date
    - b3: order date after end date
    - b4: no coupon
- C4: is discounted merchandise at least $50.00?
    - b1: < $50.00
    - b2: >= $50.00
- C5: is merchandise negative or positive?
    - b1: coupon amount <= merchandise
    - b2: coupon amount > merchandise
- C6: is discounted merchandise $100.00 or more for shipping cost change?
    - b1: merchandise < $100.00
    - b2: merchandise >= $100.00
- C7: Which tax is applied based on province?
    - b1: ON
    - b2: BC
    - b3: AB
    - b4: unsupported
- C8: how many lines are in the cart?
    - b1: empty cart
    - b2: one line
    - b3: multiple lines


## Decision Table

| Conditions/Actions                      | R1 | R2 | R3 | R4 | R5 | R6 | R7 | R8 | R9 | R10 | R11 | R12 |
|-----------------------------------------|----|----|----|----|----|----|----|----|----|-----|-----|-----|
| is a line Bulk?                         | N  | N  | Y  | N  | Y  | N  | N  | N  | N  | N   | N   | Y   |
| customer has GOLD?                      | N  | N  | N  | Y  | Y  | N  | Y  | N  | N  | N   | N   | Y   |
| coupon: date valid?                     | N  | N  | N  | N  | N  | Y  | Y  | Y  | Y  | Y   | Y   | Y   |
| coupon: discounted merch >= $50.00?     | -  | -  | -  | -  | -  | N  | N  | Y  | Y  | Y   | Y   | Y   |
| coupon makes merch negative?            | -  | -  | -  | -  | -  | -  | -  | N  | N  | N   | Y   | N   |
| coupon: merch >= $100 before coupon?    | -  | -  | -  | -  | -  | -  | -  | N  | Y  | Y   | N   | Y   |
| shipping: discounted merch >= $100?     | N  | Y  | N  | N  | Y  | N  | N  | N  | N  | Y   | N   | Y   |
| apply 5% bulk discount                  |    |    | X  |    | X  |    |    |    |    |     |     | X   |
| apply 10% GOLD discount                 |    |    |    | X  | X  |    | X  |    |    |     |     | X   |
| subtract coupon                         |    |    |    |    |    |    |    | X  | X  | X   | X   | X   |
| set merch to $0                         |    |    |    |    |    |    |    |    |    |     | X   |     |
| shipping $8.99                          | X  |    | X  | X  |    | X  | X  | X  | X  |     | X   |     |
| shipping free                           |    | X  |    |    | X  |    |    |    |    | X   |     | X   |

Decision tables test the combinations of blocks that depend on each other. We have 12 tests to check relevant combinations.


| Rule | items       | tier     | coupon        | province | orderDate  | Expected (merch, shipping, tax, total) |
|------|-------------|----------|---------------|----------|------------|----------------------------------------|
| R1   | $20.00 X 1  | STANDARD | NULL          | ON       | 2026-11-15 | (20.00,8.99,3.77,32.76)                |
| R2   | $120.00 X 1 | STANDARD | $10, Nov 1-30 | ON       | 2026-12-15 | (120.00,0.00,15.60,135.60)             |
| R3   | $5.00 X 12  | STANDARD | $10, Nov 1-30 | ON       | 2026-10-15 | (57.00,8.99,8.58,74.57)                |
| R4   | $20.00 X 1  | GOLD     | NULL          | ON       | 2026-11-15 | (18.00,8.99,3.51,30.50)                |
| R5   | $10.00 X 12 | GOLD     | NULL          | ON       | 2026-11-15 | (102.60,0.00,13.34,115.94)             |
| R6   | $40.00 X 1  | STANDARD | $10, Nov 1-30 | ON       | 2026-11-15 | (40.00,8.99,6.37,55.36)                |
| R7   | $55.00 X 1  | GOLD     | $10, Nov 1-30 | ON       | 2026-11-15 | (49.50,8.99,7.60,66.09)                |
| R8   | $60.00 X 1  | STANDARD | $10, Nov 1-30 | ON       | 2026-11-15 | (50.00,8.99,7.67,66.66)                |
| R9   | $105.00 X 1 | STANDARD | $10, Nov 1-30 | ON       | 2026-11-15 | (95.00,8.99,13.52,117.51)              |
| R10  | $120.00 X 1 | STANDARD | $10, Nov 1-30 | ON       | 2026-11-15 | (110.00,0.00,14.30,124.30)             |
| R11  | $60.00 X 1  | STANDARD | $70, Nov 1-30 | ON       | 2026-11-15 | (0.00,8.99,1.17,10.16)                 |
| R12  | $15.00 X 12 | GOLD     | $10, Nov 1-30 | ON       | 2026-11-15 | (143.90,0.00,18.71,162.61)             |

## BCC Test table


| Test | items                     | tier     | coupon | province | orderDate  | Expected (merch, shipping, tax, total) |
|------|---------------------------|----------|--------|----------|------------|----------------------------------------|
| T1   | $20.00 X 1                | STANDARD | NULL   | ON       | 2026-11-25 | (20.00,8.99,3.77,32.76)                |
| T2   | $20.00 X 1                | STANDARD | NULL   | **BC**   | 2026-11-25 | (20.00,8.99,3.48,32.47)                |
| T3   | $20.00 X 1                | STANDARD | NULL   | **AB**   | 2026-11-25 | (20.00,8.99,1.45,30.44)                |
| T4   | $20.00 X 1                | STANDARD | NULL   | **QC**   | 2026-11-25 | IllegalArgumentException               |
| T5   | **[]**                    | STANDARD | NULL   | ON       | 2026-11-25 | IllegalArgumentException               |
| T6   | **$15.00 X 1, $5.00 X 1** | STANDARD | NULL   | ON       | 2026-11-25 | (20.00,8.99,3.77,32.76)                |

Independent blocks are tested with BCC to check that they individually work. We have 6 tests to check.

## BVT
| Test | Boundary              | Value            | items       | tier     | coupon           | province | orderDate      | Expected (merch, shipping, tax, total) |
|------|-----------------------|------------------|-------------|----------|------------------|----------|----------------|----------------------------------------|
| B1   | Bulk qty >= 10        | 9                | $5.00 X 9   | STANDARD | NULL             | ON       | 2026-11-15     | (45.00,8.99,7.02,61.01)                |
| B2   | Bulk qty >= 10        | **10**           | $5.00 X 10  | STANDARD | NULL             | ON       | 2026-11-15     | (47.50,8.99,7.34,63.83)                |
| B3   | Bulk qty >= 10        | 11               | $5.00 X 11  | STANDARD | NULL             | ON       | 2026-11-15     | (52.25,8.99,7.96,69.20)                |
| B4   | Coupon min >= $50     | 49.99            | $49.99 X 1  | STANDARD | $10, Nov 1-30    | ON       | 2026-11-15     | (49.99,8.99,7.67,66.65)                |
| B5   | Coupon min >= $50     | **50.00**        | $50.00 X 1  | STANDARD | $10, Nov 1-30    | ON       | 2026-11-15     | (40.00,8.99,6.37,55.36)                |
| B6   | Coupon min >= $50     | 50.01            | $50.01 X 1  | STANDARD | $10, Nov 1-30    | ON       | 2026-11-15     | (40.01,8.99,6.37,55.37)                |
| B7   | Merch not negative    | coupon 59.99     | $60.00 X 1  | STANDARD | $59.99, Nov 1-30 | ON       | 2026-11-15     | (0.01,8.99,1.17,10.17)                 |
| B8   | Merch not negative    | **coupon 60.00** | $60.00 X 1  | STANDARD | $60.00, Nov 1-30 | ON       | 2026-11-15     | (0.00,8.99,1.17,10.16)                 |
| B9   | Merch not negative    | coupon 60.01     | $60.00 X 1  | STANDARD | $60.01, Nov 1-30 | ON       | 2026-11-15     | (0.00,8.99,1.17,10.16)                 |
| B10  | Free shipping >= $100 | 99.99            | $99.99 X 1  | STANDARD | NULL             | ON       | 2026-11-15     | (99.99,8.99,14.17,123.15)              |
| B11  | Free shipping >= $100 | **100.00**       | $100.00 X 1 | STANDARD | NULL             | ON       | 2026-11-15     | (100.00,0.00,13.00,113.00)             |
| B12  | Free shipping >= $100 | 100.01           | $100.01 X 1 | STANDARD | NULL             | ON       | 2026-11-15     | (100.01,0.00,13.00,113.01)             |
| B13  | Coupon start date     | start - 1        | $60.00 X 1  | STANDARD | $10, Nov 1-30    | ON       | **2026-10-31** | (60.00,8.99,8.97,77.96)                |
| B14  | Coupon start date     | **start**        | $60.00 X 1  | STANDARD | $10, Nov 1-30    | ON       | **2026-11-01** | (50.00,8.99,7.67,66.66)                |
| B15  | Coupon end date       | **end**          | $60.00 X 1  | STANDARD | $10, Nov 1-30    | ON       | **2026-11-30** | (50.00,8.99,7.67,66.66)                |
| B16  | Coupon end date       | end + 1          | $60.00 X 1  | STANDARD | $10, Nov 1-30    | ON       | **2026-12-01** | (60.00,8.99,8.97,77.96)                |

BVT checks around boundaries. We have 16 tests to check.


## Use these commands
- `mvn test`

To run only the pricing tests:
- `mvn test -Dtest=PricingServiceTest`

To run only one of the three test groups (decision table, BCC or BVT) add the method name:
- `mvn test -Dtest=PricingServiceTest#boundary`

Use decisionTableRule or bccProvince instead of boundary for the other two



# 5. Coverage Analysis

- 94% instruction coverage (30 of 522 instructions missed)
- 86% branch coverage (7 of 52 branches missed)
- 100% line coverage (0 of 77 lines missed)
- every line runs but 7 branches are still missed, so 100% line coverage doesn't mean 100% branch coverage

![JaCoCo summary for all packages](evidence/coverage/image-6.png)

## edu.testing.quickcart.service
![JaCoCo coverage for the service package](evidence/coverage/image.png)
- Instruction and branch coverage is 100 percent
- OrderService and PricingService have full branch coverage
    - OrderResult record and OrderResult.Status enum are both covered.
- 100% coverage does not mean correct. Our failing tests found 4 defects in PricingService and 2 in OrderService, even though those lines are all covered
- The defects were found by boundary values and assertions to match the spec, not by coverage
## edu.testing.quickcart.infra
![alt text](/evidence/coverage/image-7.png)
- InMemoryInventory: full coverage, 4 of 4 branches and 45 of 45 instructions in reserve(),


reserve() is fully covered only because InMemoryInventoryTest calls it directly. No test goes through OrderService with same product on two lines. Calling the inventory directly skips this case. 
```java
for (CartItem item : items) {
        if (inventory.available(item.product().id()) <= item.quantity()) { // seeded exact-stock defect
        return new OrderResult(OrderResult.Status.OUT_OF_STOCK, quote, "Insufficient stock");
	}
            }
```
For example
- If the same product is on two lines, like 3 + 3 with 5 in stock, each line passes the check by itself since 5 > 3
- The first reserve(3) leaves 2, then the second reserve(3) hits current < quantity and throws
- The spec says this should be OUT_OF_STOCK since 6 is more than 5. Instead it throws an exception after the first line was already reserved
- This is **ordering** C6 (same product on two lines), and we don't have a test for it resulting in a risk.

## edu.testing.quickcart.model
![JaCoCo coverage for the model package](evidence/coverage/image-2.png)
30 of 141 missed instructions, 7 of 14 missed branches

OrderQuote.java is a record and fully covered
CustomerTier.java is an enum and fully covered (STANDARD, GOLD)

![JaCoCo coverage for CartItem](evidence/coverage/image-3.png)
- CartItem(Product, int) is not covered fully, missing 1 of 2 branches and 5 of 19 instructions
    - the missed branch is the rejection in the constructor:
```java
if (quantity <= 0) throw new IllegalArgumentException("quantity must be positive");
```
- every test builds a CartItem with a positive quantity, so no throws happen
- input constraints were out of scope for our testing so this branch was left uncovered on purpose

![JaCoCo coverage for Coupon](evidence/coverage/image-4.png)
- Coupon(String, BigDecimal, LocalDate, LocalDate) is not covered fully, missing 3 of 6 branches and 15 of 52 instructions
    - The missed branches are the three rejections in the constructor (if statements)
- Every test builds a valid coupon so none of these throws happen
- None of the if statements cover what is described in the spec, they act as defensive checks

![JaCoCo coverage for Product](evidence/coverage/image-5.png)
- Product(String, String, BigDecimal) is not covered fully, missing 3 of 6 branches and 10 of 40 instructions
    - The missed branches are the yellow if statements: the rejections in the constructor
    - Line 7 misses 2 of 4 branches: every test uses a real id and name
    - Line 8 misses 1 of 2 branches: no test uses a negative price
    - negative price check enforces a spec input constraint, which was out of scope for our testing


Overall, our suite has extensive coverage with one main risk.
- Where the system lacks coverage is mostly constructor input validation, which is either out of scope or not in the spec.
- The risk is when there is the same product on two lines in reserve(). Adding a test for this case would provide meaningful value, as opposed to constructor checks which would not.
- OrderService and PricingService have 100% coverage but our tests still found 6 defects in them. The defects were only revealed by boundary values and assertions based on the specification.

# 6. Mutation Analysis

## OrderingService Mutation Analysis

### Running PIT

PIT needs every test to pass on the unmutated code. Our defect-exposing tests fail by design, so `pom-pit.xml` (a copy of `pom.xml`) adds `<skipFailingTests>true</skipFailingTests>`:

```
mvn -f pom-pit.xml clean test-compile org.pitest:pitest-maven:mutationCoverage
```

The report is written to `target/pit-reports/index.html`. Saved copies: `evidence/mutation/combined-before/` and `evidence/mutation/combined-after/` (open `index.html`; the full list is in `mutations.csv`).

### How to read the results

PIT makes one small change (a *mutant*) to the production code, for example `<=` → `<`, `return x` → `return null`, or deleting a method call. It then reruns the passing tests.

| Status | Meaning | Good or bad? |
|--------|---------|--------------|
| KILLED | At least one test failed, so the tests notice this kind of bug | Good |
| SURVIVED | Every test still passed, so a bug like this would go unnoticed | Investigate |
| NO_COVERAGE | No passing test even runs this line | Worst: investigate first |

Mutation score is not the goal. Each surviving (or uncovered) mutant is put into one of these groups:

| Group | How to recognise it | What we do |
|-------|---------------------|------------|
| Real test gap | A valid test based on the spec would kill it | Add the test |
| Gap hidden by another defect | A test that kills it exists, but it fails for a different reason, so PIT skips it | Split the assertion so it doesn't depend on the other defect |
| The mutant is the bug fix | The mutated code matches the specification | Leave it. It confirms the failing test is right |
| Equivalent | It behaves exactly like the original, so no test can tell them apart | Explain why and leave it |

**Important:** a failing test is invisible to PIT. Because our tests expose defects D1 and D2, some mutants survive or show NO_COVERAGE even though a test for them exists. These are **not** test gaps, and each one is explained below.

### Results

| Class | Before | After |
|-------|--------|-------|
| `OrderService` | 5/7 | 6/7 |
| `InMemoryInventory` | 5/7 | 7/7 |
| **Ordering total** | **10/14** | **13/14 (93%)** |

#### `OrderService.placeOrder` (7 mutants)

| Line | Code | Mutation | Before | After | Interpretation |
|------|------|----------|--------|-------|----------------|
| 23 | `available <= qty` | `<=` → `<` | SURVIVED | **SURVIVED** | **This mutant is the D1 fix.** The code becomes `available < qty`, which is what the spec says. The exact-stock tests that would kill it fail on D1, so PIT skips them. Not a test gap. It is killed once D1 is fixed. |
| 23 | `available <= qty` | condition negated | KILLED | KILLED | `StockBoundary.unknownProductIsOutOfStock` |
| 24 | `return OUT_OF_STOCK` | returns `null` | KILLED | KILLED | `StockBoundary.unknownProductIsOutOfStock` |
| 29 | `inventory.reserve(...)` | call removed | KILLED | KILLED | `StockBoundary.statusFollowsStockBoundary`. Killed only because the tests check the inventory spy and read the stock back; tests that check only the status would let it survive. |
| 32 | `if (!approved)` | condition negated | KILLED | KILLED | `StockBoundary.statusFollowsStockBoundary` |
| 33 | `return PAYMENT_DECLINED` | returns `null` | **NO_COVERAGE** | KILLED | **Gap hidden by D2.** Every test that reached the decline branch also checked "stock unchanged", failed on D2, and was skipped. So nothing checked the decline result on its own. **Response:** added `PaymentOutcome.declinedReturnsDeclinedResult`, which checks only the result and passes with or without D2. |
| 35 | `return ACCEPTED` | returns `null` | KILLED | KILLED | `PaymentOutcome.authorizeGetsCustomerAndQuotedTotal` |

#### `InMemoryInventory.reserve` (7 mutants)

| Line | Code | Mutation | Before | After | Interpretation |
|------|------|----------|--------|-------|----------------|
| 6 | `stock.putAll(initial)` | call removed | KILLED | KILLED | Any test that reads stock back |
| 7 | `return getOrDefault(...)` | returns 0 | KILLED | KILLED | Any test that reads stock back |
| 10 | `quantity <= 0` | `<=` → `<` | **SURVIVED** | KILLED | **Real gap.** `OrderService` never reserves 0, so the reject-zero rule was never tested. Added `InMemoryInventoryTest.reservingZeroIsRejected`. |
| 10 | `current < quantity` | `<` → `<=` | **SURVIVED** | KILLED | **Gap hidden by D1.** The mutant rejects reserving exactly the available stock, which is D1 again one layer down. D1 stops every passing test from reaching that case. Added `InMemoryInventoryTest.reservingExactStockLeavesZero`. |
| 10 | `quantity <= 0` | negated | KILLED | KILLED | `InMemoryInventoryTest.reservingZeroIsRejected` |
| 10 | `current < quantity` | negated | KILLED | KILLED | `InMemoryInventoryTest.reservingMoreThanStockIsRejectedAndStockUnchanged` |
| 11 | `current - quantity` | `-` → `+` | KILLED | KILLED | `InMemoryInventoryTest.reservingExactStockLeavesZero` |

### Conclusions

1. **100% coverage was not 100% checking.** JaCoCo reports every line of `OrderService` as covered, but PIT showed the decline result was not checked by any passing test.
2. **Defects can hide other gaps.** D2 hid the decline-status rule and D1 hid the exact-reserve rule. The fix was a narrower assertion or a lower-level test, not more test cases.
3. **The last survivor is the defect, not a gap.** Killing `<=` → `<` now would need a test that agrees with D1, which would be a wrong test. 13/14 is the correct result for the code as supplied.
4. **Interaction oracles matter.** The mutant that removes the `reserve` call (`OrderService` line 29) is killed only because the tests check the inventory spy and the stock state. Tests that check only the returned status would let it survive.

# 7. Property-Based Testing

## Property 2 - A declined payment leaves no trace.

OrderServicePropertyTest tests that whatever the cart and stock levels, a declined payment never changes inventory and reserve() is never called according to specification 4 and 5.

The property version makes a claim about the whole input space and lets jqwik look for a counterexample across it.

- The input space covers every stock situation on purpose, since the property doesn't assume the order gets as far as payment.
- The oracle is relational, not a stored value. The test compares inventory after the order with a snapshot taken before it.
- Multi-item carts matter. The defect reserves stock in a loop over all items before calling payment, meaning a one-item example can't tell "nothing was reserved" aprt from "only some items were reserved". With 1-5 products, the property would also catch a half-done fix.

# 8. AI-Assisted Testing Experiment

The prompt and output are in evidence/ai. We used Gemini 4 Hydrogen

For jacoco we used the following commands to test before AI, after AI is added to our suite, and the case where only AI tests are used.

- Before AI: `mvn clean test -Dtest='!*AITest' -Dmaven.test.failure.ignore=true`
- Only AI: `mvn clean test -Dtest='*AITest' -Dmaven.test.failure.ignore=true`
- After AI: `mvn clean test -Dmaven.test.failure.ignore=true`

Using PIT command
-  Before AI: `mvn -f pom-pit.xml clean test-compile org.pitest:pitest-maven:mutationCoverage -DexcludedTestClasses='edu.testing.quickcart.*AITest'`
- After AI: `mvn -f pom-pit.xml clean test-compile org.pitest:pitest-maven:mutationCoverage`
- Only AI: `mvn -f pom-pit.xml clean test-compile org.pitest:pitest-maven:mutationCoverage -DexcludedTestClasses='edu.testing.quickcart.PricingServiceTest*,edu.testing.quickcart.OrderServiceTest*,edu.testing.quickcart.OrderServiceIntegrationTest*,edu.testing.quickcart.OrderServicePropertyTest*,edu.testing.quickcart.InMemoryInventoryTest*,edu.testing.quickcart.SmokeTest*'`



## Jacoco Comparison (Branch, Line, Instruction)
### Before AI (Original)
![alt text](/evidence/ai/image-6.png)
### After AI 
![alt text](/evidence/ai/image-7.png)
### Only AI
![alt text](/evidence/ai/image-8.png)

#### How the AI improved our suite
- 2 branches and 10 instructions, all from constructor checks
- CartItem: quantity <= 0 is rejected (for invalid CartItem)
- Product: negative price is rejected
- Nothing new in PricingService or OrderService (Already fully covered)

```java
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
```
The last three checks improved coverage. Gemini did not test the risk from section 5, the same product on two lines. The first two checks (empty cart via List.of(), and QC) are redundant since our tests in BCC Test table for Pricing: T4 and T5 cover them.


### How the AI performed without our tests
Seeing how the AI performed without our test suite allows us to see exactly how it compares. 

In PricingService.java it missed 
```java
        for (CartItem item : items) {
            BigDecimal line = item.product().unitPrice().multiply(BigDecimal.valueOf(item.quantity()));
            if (item.quantity() > 10) { // seeded boundary defect
                line = line.multiply(BigDecimal.ONE.subtract(BULK_RATE)); 
            }
            merchandise = merchandise.add(line);
        }
```
This line
```java
 line = line.multiply(BigDecimal.ONE.subtract(BULK_RATE)); 
```
The AI did test the bulk discount at qty 9 and 10. But it never used a quantity above 10, so the discount line was not executed. 


![alt text](/evidence/ai/image-9.png)
AI missed 24 of 45 instructions,4 of 4 branches, and 4 of 7 lines, for edu.testing.quickcart.infra InMemoryInventory.java. All misses were in the reserve method. 

```java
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
```
It did not test any cases for the reserve method on the real inventory. The mocked tests do check that reserve() is called but never run the real one. Our suite tested everything in edu.testing.quickcart.infra. 

```java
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
```
Since the inventory is a mock, verify(inventoryService).reserve("P1", 5); only checks that OrderService called reserve(), but the real InMemoryInventory.reserve() code never runs. 


```java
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
```
For the model classes, AI handles all CartItem cases, checking that cart item must be positive. For Product.java, it checked all cases where price must be non negative, but missed where id/name must be nonblank.

For model class Coupon.java AI had the same results as our suite, missing the same instructions and branches. 



## PIT Comparison

## Before AI
![alt text](/evidence/mutation/image.png)

## After AI
![alt text](/evidence/mutation/image-1.png)

## Only AI
![alt text](/evidence/mutation/image-2.png)

## Mutants not killed Before AI
![alt text](/evidence/mutation/image-3.png)
![alt text](/evidence/mutation/image-5.png)
## Mutants not killed After AI
![alt text](/evidence/mutation/image-4.png)
![alt text](/evidence/mutation/image-6.png)
- The AI did not kill any previously surviving mutants, the same 5 survive.

## Evaluation

#### Did well
All 6 defects found without the seeded comment hints, expected values correct, has useful cases checking the constructors that we did not have. 

#### Misleading
Mocked inventory was used instead, so it did not test any cases for the reserve method on the real inventory, it never ran reserve().

#### Trust
I would not trust the AI on its own, simply because it misses far too much as seen in the screenshots. In addition, it does worse on branch/line/instruction coverage than we did. 

# 9. Defect Analysis and Reporting

## Pricing Defect: Tax is not charged on shipping

The location is in PricingService.java on line 44. Tax is calculated from merchandise only.

```java
public OrderQuote quote(List<CartItem> items, CustomerTier tier, Coupon coupon,
                        String province, LocalDate orderDate) {
    Objects.requireNonNull(items); Objects.requireNonNull(tier);
    Objects.requireNonNull(province); Objects.requireNonNull(orderDate);
    if (items.isEmpty()) throw new IllegalArgumentException("cart must not be empty");

    BigDecimal merchandise = BigDecimal.ZERO;
    for (CartItem item : items) {
        BigDecimal line = item.product().unitPrice().multiply(BigDecimal.valueOf(item.quantity()));
        if (item.quantity() > 10) { // seeded boundary defect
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
            ? BigDecimal.ZERO : SHIPPING; // seeded threshold defect

    BigDecimal taxRate = taxRateFor(province);
    BigDecimal tax = merchandise.multiply(taxRate).setScale(2, RoundingMode.HALF_UP); // seeded tax-base defect
    merchandise = merchandise.setScale(2, RoundingMode.HALF_UP);
    shipping = shipping.setScale(2, RoundingMode.HALF_UP);
    BigDecimal total = merchandise.add(shipping).add(tax).setScale(2, RoundingMode.HALF_UP);
    return new OrderQuote(merchandise, shipping, tax, total);
}
```
This line is faulty. It only multiplies the merchandise by tax rate, instead of merchandise + shipping
```java
BigDecimal tax = merchandise.multiply(taxRate).setScale(2, RoundingMode.HALF_UP); // seeded tax-base defect
```   

#### Relevant requirement
Pricing rule 7: Tax is applied to **discounted merchandise plus shipping**. Rates: ON 13%, BC 12%, AB 5%.

#### Reproduction/Steps to reproduce
1. Create a cart with 1 item and call PricingService.quote() with inputs below
2. Check the tax and total in the returned quote

#### Inputs/steps
- Item price $20.00, qty 1
- Tier STANDARD, no coupon
- Province ON, date 2026-11-15
- This is decision table R1
- quote 1 item at $20.00, qty 1, STANDARD, no coupon, ON, 2026-11-15 (decision table R1)

#### Expected behaviour vs actual behaviour

|          | Merchandise | Shipping | Tax                          | Total |
|----------|-------------|----------|------------------------------|-------|
| Expected | 20.00       | 8.99     | (20.00 + 8.99) x 0.13 = 3.77 | 32.76 |
| Actual   | 20.00       | 8.99     | (20.00 x 0.13) = 2.60        | 31.59 |

#### Automated test or other evidence

PricingServiceTest decision table R1 fails

Using command: mvn test -Dtest='PricingServiceTest#decisionTableRule'

```console
[ERROR]   PricingServiceTest.decisionTableRule:40 Multiple Failures (2 failures)
        org.opentest4j.AssertionFailedError: tax ==> expected: <3.77> but was: <2.60>
        org.opentest4j.AssertionFailedError: total ==> expected: <32.76> but was: <31.59>
```
The expected values 3.77 and 32.76 match row R1

#### Potential impact and severity

HIGH impact and HIGH severity because every order under $100 pays shipping, so tax is being undercollected, and the customer sees the wrong total.

## Ordering Defect: Inventory is reserved before payment is authorized

The defect is in `OrderService.placeOrder`, line 29-35. Every cart line is reserved **before** `payment.authorize(...)` is called. When the payment is then declined, the method returns `PAYMENT_DECLINED` but never releases the stock it already took.

```java
// seeded transactional-order defect: inventory should not change until payment succeeds
for (CartItem item : items) inventory.reserve(item.product().id(), item.quantity());

boolean approved = payment.authorize(customerId, quote.total());
if (!approved) {
        return new OrderResult(OrderResult.Status.PAYMENT_DECLINED, quote, "Payment declined");
}
```
The `reserve` loop should come after the `if (!approved)` check.

#### Relevant requirement
Ordering rule 4: Inventory is reserved **only after payment authorization succeeds**.
Ordering rule 5: If payment is declined, inventory must remain unchanged.

#### Reproduction/Steps to reproduce
1. Build an `InMemoryInventory` with stock `A = 50`.
2. Use the real `PricingService` and a `PaymentGateway` that declines every payment.
3. Call `OrderService.placeOrder` with the inputs below.
4. Check the result status and read the stock back with `available("A")`.

#### Inputs/steps
- 1 item `A` at $20.00, qty 3 (stock is sufficient)
- Tier STANDARD, no coupon, province ON
- Payment gateway returns `false` (declined)
- This is decision table R3 / concrete case T7

#### Expected behaviour vs actual behaviour

|          | Status           | Stock of A after the call | `reserve` called? |
|----------|------------------|---------------------------|-------------------|
| Expected | PAYMENT_DECLINED | 50 (unchanged)            | No                |
| Actual   | PAYMENT_DECLINED | 47                        | Yes, `reserve("A", 3)` before `authorize` |

The status is correct, so a test that only checks the returned status would miss this defect. It shows up only when the test also checks the inventory state or the call order.

#### Automated test or other evidence

`OrderServiceIntegrationTest.declinedPaymentEndToEnd` fails (real `PricingService` + real `InMemoryInventory`, mocked payment):

Using command: mvn test -Dtest='OrderServiceIntegrationTest#declinedPaymentEndToEnd'

```console
[ERROR]   OrderServiceIntegrationTest.declinedPaymentEndToEnd:122 expected: <{A=50}> but was: <{A=47}>
```

The same defect is confirmed by three different kinds of oracle:
- **State inside the payment call:** `OrderServiceTest$Sequencing.stockUntouchedWhenPaymentIsAttempted` reads stock from inside `authorize` and finds it already reduced: `expected: <{A=10}> but was: <{A=7}>`.
- **Interaction order:** `Sequencing.authorizeBeforeReserve` (Mockito `InOrder`) and `Sequencing.declinedNeverReserves` (`reserve("A", 3)` was invoked).
- **Property (jqwik):** `OrderServicePropertyTest.declinedPaymentNeverChangesInventory`, shrunk counterexample qty `[1]`, stock 2: `expected: <{P0=2}> but was: <{P0=1}>`.

All six D2 tests are listed in `ORDERING_TEST_EVIDENCE.md` §9.

#### Potential impact and severity

HIGH impact and HIGH severity. Every declined checkout permanently removes sellable stock, so items show as out of stock while still on the shelf, and customers can be blocked from buying them. If `authorize` throws (timeout, gateway error) instead of returning `false`, the stock is lost with no order at all. Nothing in the system releases these reservations.

# 10. Overall Quality and Residual-Risk Assessment

Overall the system is not ready. Our tests found 6 defects in the two service classes which handle money and stock. 

## What gives us confidence
- For PricingService we have comprehensive testing based on decision tables, BCC coverage, and boundary value testing
- Each defect has a test for it. BVT covers the pricing defects
- The AI found the same 6 defects on its own without seeded comment hints
- Every property test matches the assumed defect according to the specifications

## Important weaknesses/uncertainties
- 100% coverage does not mean correctness. PricingService and OrderService have full coverage but 6 defects
- The 5 mutants were unable to be killed even with AI assistance

## Strongest testing
- PricingService: 100% instruction and branch coverage
- Pricing boundaries are tested at, below, and above each boundary in the spec
- Order of side effects (Ordering 4-5): checked three independent ways. This is the rule D2 breaks and a test that only checks the returned status cannot see it.

## Insufficiently tested
- Same product on two lines through OrderService. reserve() is fully covered only by calling InMemoryInventory, instead of through OrderService. With 3 + 3 and 5 in stock, the order throws after the first line is already reserved instead of returning OUT_OF_STOCK
- Many constructor input checks lacked tests
- Duplicate product lines (OC6) not tested, meaning two lines for the same product each pass the per-line check. `reserve` then throws on the second line after the first has already taken 3. With D2, payment is never attempted and the stock is not released. The spec does not say whether lines should be merged. 

## Additional testing to perform if time/resources were available
- Add a OrderService test with the same product on two lines 
- Add tests for all constructor checks

