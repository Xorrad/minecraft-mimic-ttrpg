package me.mimic.ttrpg.core.riding;

import org.bukkit.entity.Player;

// How a rider's screen looks while riding. Without ProtocolLib it can't be changed.
public interface RiderView {

    // The rider just got on.
    void start(Player rider);

    // Sent again regularly while riding, in case the server undid it in between.
    void refresh(Player rider);

    // The rider got off: back to normal.
    void stop(Player rider);

    RiderView NONE = new RiderView() {
        @Override public void start(Player rider) {}
        @Override public void refresh(Player rider) {}
        @Override public void stop(Player rider) {}
    };
}
