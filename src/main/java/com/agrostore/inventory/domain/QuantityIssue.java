package com.agrostore.inventory.domain;

/** code: NOT_WHOLE_NUMBER | BELOW_MIN | OFF_STEP | TOO_MANY_DECIMALS | PIECE_NOT_PARTIAL */
public record QuantityIssue(String code, String message) {
}
