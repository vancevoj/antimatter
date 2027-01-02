package rip.antimatter.bench;

import rip.antimatter.early.GlowBench;
import java.util.ArrayList;
import java.util.List;

/** What a run has found out. Nothing in here says who has played: no name, no account, no folder. */
public final class Result {
    /** The tests, in the order they ran. */
    public final List<GlowBench.Row> rows = new ArrayList<>();
    /** The computer and the settings: name and value. */
    public final List<String[]> facts = new ArrayList<>();
    /** One line under the title: the versions. */
    public String line = "";
    /** One sentence when something did not go as planned, else null. */
    public String note;
    /** What the player wrote about the run, before it is sent. */
    public String feedback = "";
    /** The report for the site as text, or null: only a complete run has one. */
    String json;

    public boolean sendable() {
        return json != null;
    }

    public String report() {
        return json == null ? null : Feedback.into(json, feedback);
    }
}
