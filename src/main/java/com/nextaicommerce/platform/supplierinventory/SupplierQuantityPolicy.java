package com.nextaicommerce.platform.supplierinventory;


/** Threshold is on verified raw source quantity. Cap is sold marketplace units. */
public final class SupplierQuantityPolicy {
    public enum Gate { QUALIFIES, BELOW_THRESHOLD, UNVERIFIED }
    public record Decision(Gate gate, Integer newSnapshotAllowance) {}
    public static Decision evaluate(Long supplierQuantity, boolean basisVerified, long threshold, long fixedQuantity) {
        if (threshold < 0 || fixedQuantity < 1 || fixedQuantity > Integer.MAX_VALUE)
            throw new IllegalArgumentException("Choose a nonnegative threshold and a positive whole SKU quantity within the inventory publisher integer range.");
        if (!basisVerified || supplierQuantity == null) return new Decision(Gate.UNVERIFIED, null);
        if (supplierQuantity < 0) throw new IllegalArgumentException("Supplier quantity cannot be negative.");
        return supplierQuantity >= threshold ? new Decision(Gate.QUALIFIES, (int)fixedQuantity)
            : new Decision(Gate.BELOW_THRESHOLD, 0);
    }
    private SupplierQuantityPolicy() {}
}
