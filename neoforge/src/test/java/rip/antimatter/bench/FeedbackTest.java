package rip.antimatter.bench;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FeedbackTest {
    @Test
    void theWordsArriveAsWritten() {
        String words = "Great!\nBut \"New Land\" stutters \\ \u00e1\u00f1 \ud83d\ude00 {\"a\":1}";
        var o = JsonParser.parseString(Feedback.into("{\"core\":\"1\",\"tests\":[{\"a\":2}]}", "  " + words + "\u0000\u202e\n")).getAsJsonObject();
        assertEquals(words, o.get("feedback").getAsString());
        assertEquals("1", o.get("core").getAsString());
    }

    @Test
    void nothingWrittenChangesNothing() {
        assertEquals("{\"a\":1}", Feedback.into("{\"a\":1}", " \n "));
    }

    @Test
    void itHasAnEnd() {
        assertEquals(Feedback.MOST, Feedback.clean("x".repeat(5000)).length());
        assertEquals(Feedback.MOST - 1, Feedback.clean("x".repeat(Feedback.MOST - 1) + "\ud83d\ude00").length());
    }

    @Test
    void theReportNamesTheCollectorAndWhyAFeatureFailed() {
        assertEquals("G1", Report.collector(java.util.List.of("G1 Young Generation", "G1 Concurrent GC", "G1 Old Generation")));
        assertEquals("ZGC", Report.collector(java.util.List.of("ZGC Minor Cycles", "ZGC Minor Pauses")));
        assertEquals("Parallel", Report.collector(java.util.List.of("PS MarkSweep", "PS Scavenge")));
        assertEquals("Serial", Report.collector(java.util.List.of("Copy", "MarkSweepCompact")));
    }
}
