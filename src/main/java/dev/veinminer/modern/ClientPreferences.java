package dev.veinminer.modern;

/** Pure legacy client activation policy, separate from Minecraft input handling. */
final class ClientPreferences {
    enum Mode { PRESSED, RELEASED, SNEAK, NO_SNEAK, DISABLED }
    static boolean active(Mode mode, boolean pressed, boolean sneaking) {
        return switch (mode) {
            case PRESSED -> pressed;
            case RELEASED -> !pressed;
            case SNEAK -> sneaking;
            case NO_SNEAK -> !sneaking;
            case DISABLED -> false;
        };
    }
}
