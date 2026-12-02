package com.agrostore.inventory.exception;

public class UnitHasSealedStockException extends InventoryBusinessException {
    public UnitHasSealedStockException(String unitName, int sealedCount) {
        super(400, "UNIT_HAS_SEALED_STOCK",
              "Unit '" + unitName + "' still has " + sealedCount
                      + " sealed package(s); this change is not allowed while sealed stock exists");
    }
}
