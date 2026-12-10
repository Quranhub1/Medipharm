package medipharm.security;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class IdleSessionManagerTest {
    @Test
    void inactivityTimeoutIsExactlyOneHour() {
        assertEquals(60, IdleSessionManager.IDLE_TIMEOUT.toMinutes());
        assertEquals(3_600, IdleSessionManager.IDLE_TIMEOUT.toSeconds());
    }
}
