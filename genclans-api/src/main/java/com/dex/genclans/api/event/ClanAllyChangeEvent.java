package com.dex.genclans.api.event;

import com.dex.genclans.api.Clan;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/**
 * Two clans became allies ({@link #formed()} true) or the alliance ended (false: removed by one side, or the other
 * clan was disbanded). Called once per clan of the pair, on the main thread, after the change is saved.
 */
public final class ClanAllyChangeEvent extends ClanEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID other;
    private final boolean formed;

    public ClanAllyChangeEvent(Clan clan, UUID other, boolean formed) {
        super(clan);
        this.other = other;
        this.formed = formed;
    }

    /** The other clan of the pair (it no longer exists when it was disbanded). */
    public UUID other() {
        return other;
    }

    public boolean formed() {
        return formed;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
