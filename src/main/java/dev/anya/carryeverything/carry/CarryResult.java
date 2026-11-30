package dev.anya.carryeverything.carry;

public record CarryResult(boolean success, String message) {
    public static CarryResult ok() { return new CarryResult(true, "Carrying."); }
    public static CarryResult deny(String reason) { return new CarryResult(false, reason); }
}
