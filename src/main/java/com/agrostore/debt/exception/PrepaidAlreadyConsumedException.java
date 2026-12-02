package com.agrostore.debt.exception;

import java.math.BigDecimal;

/**
 * DEBT-07 / D11: the surplus of this payment has already been spent on a later sale, so
 * putting it back would create money out of nothing.
 */
public class PrepaidAlreadyConsumedException extends DebtBusinessException {

    public PrepaidAlreadyConsumedException(String paymentRef, BigDecimal needed, BigDecimal available) {
        super(422, "PREPAID_ALREADY_CONSUMED",
                "need=" + needed.toPlainString() + " available=" + available.toPlainString(),
                "Tiền dư của phiếu " + paymentRef + " đã được dùng cho đơn hàng khác, không thể huỷ phiếu thu");
    }
}
