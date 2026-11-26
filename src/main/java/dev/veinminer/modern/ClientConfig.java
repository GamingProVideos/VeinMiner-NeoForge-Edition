package dev.veinminer.modern;

import net.neoforged.neoforge.common.ModConfigSpec;

final class ClientConfig {
    static final ModConfigSpec SPEC;
    static final ModConfigSpec.EnumValue<ClientPreferences.Mode> MODE;
    static {
        var b = new ModConfigSpec.Builder();
        MODE = b.comment("Default client activation: PRESSED, RELEASED, SNEAK, NO_SNEAK or DISABLED. Rebind the key in Minecraft Controls.")
                .defineEnum("preferredMode", ClientPreferences.Mode.PRESSED);
        SPEC=b.build();
    }
}
