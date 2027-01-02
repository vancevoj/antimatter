package rip.antimatter.bench;

/** What the pages for sending a result say, in one place. */
public final class Words {
    public static final String GET = "Get a Free Cape", SEND = "Send Result", AGREE = "Agree and Send", SEND_NOW = "Send", READ = "Read the Report", BACK = "Back", MINE = "Get My Cape", REDEEM = "Get It and Open the Designer";
    private static final String HOLDS = "It contains your hardware, your system and versions, your settings, your mods, the measured times and what you write here. Your name, account and worlds are not included.";
    public static final String[] GET_TEXT = {"For a limited time, you get a free cape for sending your result.", HOLDS}, SEND_TEXT = {"Your result helps make Antimatter faster.", HOLDS};
    public static final String FEEDBACK = "How did it run for you? Great, horrible or anything in between: please write a few words about it. Every comment is read and helps to improve Antimatter much faster.",
            FEEDBACK_HINT = "Your feedback (optional)";
    public static final int FEEDBACK_MOST = Feedback.MOST;
    public static final String SMALL = "By sending it you agree to the terms and privacy policy on antimatter.rip.";
    public static final String SENDING = "Sending your result...", ARRIVED_CAPE = "Your result has arrived. Your free cape is ready.", ARRIVED = "Your result has arrived. Thank you!",
            ENDED = "Your result has arrived. Thank you! Unfortunately, free capes are no longer available.", UNREACHABLE = "Could not reach antimatter.rip. Try again or check your connection.",
            REFUSED = "The site did not accept this result. Please report it on Discord.";
    public static final String REDEEM_TITLE = "Your Free Cape", REDEEM_TEXT = "This cape goes to the Minecraft account you are playing with. Your username is checked once, and your result is not linked to it.\n\nYour free cape is reserved for this account. Connect an email address on the page that opens now, and you wear it.\n\nEveryone who plays with Antimatter can see your cape.";

    private Words() {
    }

    /** What to say about an answer. {@code owner}: the account has a cape already. */
    public static String about(Upload.Reply r, boolean owner) {
        switch (r.kind()) {
            case UNREACHABLE: return UNREACHABLE;
            case REFUSED: return REFUSED;
            case ARRIVED: return owner ? ARRIVED : r.claim() != null ? ARRIVED_CAPE : r.ended() ? ENDED : ARRIVED;
            default: throw new AssertionError(r.kind());
        }
    }
}
