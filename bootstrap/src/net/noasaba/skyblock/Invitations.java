package net.noasaba.skyblock;

import java.util.*;
import java.time.Clock;

/** Main thread only. Restart invalidates pending offers, never accepted memberships. */
final class Invitations {
    private final Clock clock;
    private final Map<Key,Long> offers = new HashMap<>();
    record Key(UUID owner, UUID guest) {}
    Invitations(Clock clock) { this.clock=clock; }
    private void expire() { long now=clock.millis(); offers.values().removeIf(end->end<=now); }
    boolean offer(UUID owner,UUID guest) {
        expire();
        return !owner.equals(guest) && offers.putIfAbsent(new Key(owner,guest),clock.millis()+600000L)==null;
    }
    boolean pending(UUID owner,UUID guest) {
        expire();
        return offers.containsKey(new Key(owner,guest));
    }
    boolean consume(UUID owner,UUID guest) {
        expire();
        return offers.remove(new Key(owner,guest))!=null;
    }
    static int x(int slot) { return ((slot-11)%32)*1600; }
    static int z(int slot) { return (1+(slot-11)/32)*1600; }
}
