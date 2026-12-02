package com.agrostore.customers.persistence;

public enum AreaUnit {
    /**
     * 1 công (Mekong Delta) = 1 000 m² = 0.1 ha.
     * Some northern provinces use công ≈ 360 m² — this codebase always uses the
     * southern/Mekong definition.
     */
    CONG,
    /**
     * 1 sào (Bắc bộ) = 360 m² = 0.036 ha.
     * WARNING: sào varies by region — southern sào (Nam bộ) = 500 m² = 0.05 ha.
     * This codebase uses the northern (Bắc bộ) value: 0.036 ha.
     */
    SAO,
    /**
     * 1 hectare = 10 000 m² = 1.0 ha.
     */
    HECTARE;

    public double areaInHectares() {
        return switch (this) {
            case CONG    -> 0.1;
            case SAO     -> 0.036;
            case HECTARE -> 1.0;
        };
    }
}
