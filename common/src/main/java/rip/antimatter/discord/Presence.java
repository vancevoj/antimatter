package rip.antimatter.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/** All that Discord is told. */
final class Presence {
    static final String MENUS = "In the menus", ALONE = "Singleplayer", TOGETHER = "Multiplayer";
    final String where, game;
    final long since;

    Presence(String where, String game, long since) {
        this.where = where;
        this.game = game;
        this.since = since;
    }

    boolean same(Presence o) {
        return o != null && where.equals(o.where) && game.equals(o.game) && since == o.since;
    }

    /** The message of Discord's own protocol for programs on the same computer. */
    String json(long process, int number) {
        JsonObject times = new JsonObject(), pictures = new JsonObject(), button = new JsonObject(), activity = new JsonObject(), args = new JsonObject(), all = new JsonObject();
        times.addProperty("start", since);
        pictures.addProperty("large_image", "https://antimatter.rip/icon-180.png");
        pictures.addProperty("large_text", "Antimatter");
        button.addProperty("label", "Get Antimatter");
        button.addProperty("url", "https://antimatter.rip");
        JsonArray buttons = new JsonArray();
        buttons.add(button);
        activity.addProperty("details", where);
        activity.addProperty("state", "Minecraft " + game);
        activity.add("timestamps", times);
        activity.add("assets", pictures);
        activity.add("buttons", buttons);
        args.addProperty("pid", process);
        args.add("activity", activity);
        all.addProperty("cmd", "SET_ACTIVITY");
        all.add("args", args);
        all.addProperty("nonce", Integer.toString(number));
        return all.toString();
    }
}
