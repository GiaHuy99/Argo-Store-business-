package com.agrostore.inventory.domain;

import java.math.BigDecimal;
import java.util.List;

/**
 * Result of allocating one sale entry against stock (BR-16).
 *
 * @param baseQty                    total base quantity taken (qty × factor)
 * @param sealedTakenOfRequestedUnit sealed packages of the requested unit handed over whole
 * @param takenFromLoose             base quantity taken from loose stock that existed before this entry
 * @param takenFromOpened            base quantity taken from packages opened by this entry
 * @param taken                      TAKEN pack events (0 or 1 element)
 * @param opened                     OPENED pack events, one per unit
 * @param after                      stock state after the entry
 */
public record Allocation(BigDecimal baseQty, int sealedTakenOfRequestedUnit,
                         BigDecimal takenFromLoose, BigDecimal takenFromOpened,
                         List<PackMove> taken, List<PackMove> opened,
                         StockSnapshot after) {
}
