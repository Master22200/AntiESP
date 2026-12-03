package com.example.examplemod;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class Config {

    private Config() {
        // Utility class.
    }

    private static final ModConfigSpec.Builder BUILDER =
            new ModConfigSpec.Builder();

    /*
     * ContainerGuard configuration.
     *
     * The actual visibility distances and ray-tracing parameters
     * are currently defined directly by the protection system.
     * This config class remains available for future settings and
     * for the NeoForge common configuration file.
     */
    public static final ModConfigSpec SPEC =
            BUILDER.build();
}