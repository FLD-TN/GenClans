package com.dex.genclans.gencore;

import java.util.UUID;
import java.util.function.BiFunction;

/**
 * {@code %genclans_tag%}: the team tag with its Team Cosmetics (tag colour, bracket colour, bracket symbol), e.g.
 * {@code &8[&fhogohoho&8]}. Without GenCore (no cosmetics) the plain default.
 */
public final class TeamTag {

    private static volatile BiFunction<UUID, String, String> styler;

    private TeamTag() {
    }

    static void configure(BiFunction<UUID, String, String> f) {
        styler = f;
    }

    public static String of(UUID clan, String plainName) {
        BiFunction<UUID, String, String> f = styler;
        if (f != null) {
            try {
                return f.apply(clan, plainName);
            } catch (Throwable ignored) {
                // GenCore gone: default below
            }
        }
        return "&8[&f" + plainName + "&8]";
    }
}
