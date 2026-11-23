package com.dex.genclans.clan;

import java.util.Locale;
import java.util.Optional;

/**
 * Role permissions that {@code roles.yml} can grant to Phó Bang and Thành Viên (§9). The Minh Chủ has them all;
 * changing roles, transferring the leader and disbanding are leader-only and not listed here.
 */
public enum RolePermission {
    INVITE_MEMBERS,
    KICK_MEMBERS,
    RENAME_CLAN,
    SET_DESCRIPTION,
    EDIT_FLAG,
    MODIFY_FRIENDLY_FIRE,
    /** Team Permissions menu: change what lower roles may do (B69). */
    MANAGE_PERMISSIONS,
    /** Open the clan vault; every role had it before 1.5 (B69). */
    USE_VAULT,
    /** /clan sethome, /clan delhome (19/11/2026). */
    SET_HOME,
    /** /clan home (19/11/2026). */
    USE_HOME,
    /** GenCore: place a cube core (claim a cube) for the clan (19/11/2026). */
    PLACE_CORE,
    /** GenCore: break / give up a cube core of the clan (19/11/2026). */
    BREAK_CORE,
    /** Open the Team Management tab (team shop + Team Permissions), like Pika (19/11/2026). */
    OPEN_MANAGEMENT,
    /** GenCore: upgrade / pick up turrets other members placed (own turrets always) (19/11/2026). */
    MANAGE_TURRETS,
    /**
     * Alliances: send / accept / deny requests, end an alliance (owner 23/11/2026). It took the place of
     * USE_CLAN_CHAT: clan chat is open to every member now.
     */
    MANAGE_ALLIES;

    public static Optional<RolePermission> parse(String name) {
        if (name == null) return Optional.empty();
        try {
            return Optional.of(valueOf(name.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }
}
