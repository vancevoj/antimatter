package ee.vance.antimatter.frame;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FramePollTest {
    @Test
    void mustHaveARealSecondPollAfterEverySwap() {
        FramePoll poll = new FramePoll();
        assertFalse(poll.recent(1, 10));
        poll.completed(1, 20);
        assertTrue(poll.recent(1, 1_000_019));
        assertFalse(poll.recent(1, 1_000_019));
        poll.completed(1, 30);
        assertFalse(poll.recent(1, 1_000_030));
        poll.completed(1, 40);
        assertFalse(poll.recent(1, 39));
    }

    @Test
    void changedOrMissingWindowForcesBothPolls() {
        FramePoll poll = new FramePoll();
        poll.completed(3, 100);
        assertFalse(poll.recent(2, 101));
        assertFalse(poll.recent(3, 102));
        poll.completed(0, 110);
        assertFalse(poll.recent(0, 111));
    }

    @Test
    void wideRuleSeesOnlyTheWindowOfTheLastCompletedPoll() {
        FramePoll poll = new FramePoll();
        poll.completed(5, 100);
        assertFalse(poll.recent(5, 5_000_000)); // too old for the narrow rule
        assertTrue(poll.lastHandle() == 5); // but a completed post-swap poll of this window exists
        assertFalse(poll.recent(5, 5_000_001));
        assertTrue(poll.lastHandle() == 0); // no completed poll since the last check: both polls run
    }
}
