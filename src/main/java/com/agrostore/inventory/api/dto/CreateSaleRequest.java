package com.agrostore.inventory.api.dto;

import com.agrostore.debt.persistence.PaymentMethod;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * DEBT-01 / DEBT-05 (contracts §F): a sale can now be settled partly or wholly on credit.
 *
 * @param customerId          {@code null} = walk-in; required as soon as the sale leaves a debt
 * @param amountPaid          {@code null} = paid in full (i.e. {@code total - prepaidApplied})
 * @param paymentMethod       a label only; {@code null} = {@code CASH}
 * @param dueDate             {@code null} = sale date + the customer's grace days (D7)
 * @param creditOverrideReason mandatory only when the credit limit is exceeded (DEBT-05)
 */
public record CreateSaleRequest(
        @NotEmpty @Valid List<SaleLineItemRequest> lineItems,
        Long customerId,
        @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal amountPaid,
        PaymentMethod paymentMethod,
        LocalDate dueDate,
        @Size(max = 200) String creditOverrideReason
) {

    /** Walk-in sale paid in full — the shape used before DEBT-01 and by internal callers. */
    public CreateSaleRequest(List<SaleLineItemRequest> lineItems) {
        this(lineItems, null, null, null, null, null);
    }
}
