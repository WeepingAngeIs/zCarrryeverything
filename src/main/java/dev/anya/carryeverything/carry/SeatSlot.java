package dev.anya.carryeverything.carry;

import java.util.Locale;

/** One logical attachment per carrier and slot. Ordinals are part of the seat network schema. */
public enum SeatSlot {
    HEAD, LEFT_SHOULDER, RIGHT_SHOULDER, HAND;

    public boolean isShoulder() { return this == LEFT_SHOULDER || this == RIGHT_SHOULDER; }

    public static SeatSlot parse(String value) {
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "head" -> HEAD;
            case "left", "left_shoulder" -> LEFT_SHOULDER;
            case "right", "right_shoulder" -> RIGHT_SHOULDER;
            case "hand" -> HAND;
            default -> throw new IllegalArgumentException("Unknown seat: " + value);
        };
    }

    public static SeatSlot fromOrdinal(int value) {
        return value >= 0 && value < values().length ? values()[value] : HEAD;
    }
}
