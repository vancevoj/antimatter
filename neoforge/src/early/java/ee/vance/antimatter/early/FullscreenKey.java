package ee.vance.antimatter.early;

/**
 * The key that switches between full screen and a window, as options.txt has it, for the time before the game can read
 * it: F11, or what the player chose instead (a key by name, by number, a mouse button, or none).
 */
public final class FullscreenKey {
    private static final int KEY = 0, PLACE = 1, MOUSE = 2, NONE = 3;
    /**
     * The game's names without "key.keyboard.", GLFW's number (Minecraft 1.21.1) and SDL's place on the keyboard (26.x);
     * "-": that version does not know the key. Letters, digits and F keys are counted below.
     */
    private static final String KEYS = "num.lock 282 83 keypad.add 334 87 keypad.decimal 330 220 keypad.enter 335 88 keypad.equal 336 103 "
            + "keypad.multiply 332 85 keypad.divide 331 84 keypad.subtract 333 86 down 264 81 left 263 80 right 262 79 "
            + "up 265 82 apostrophe 39 52 backslash 92 49 comma 44 54 equal 61 46 grave.accent 96 53 left.bracket 91 47 "
            + "minus 45 45 period 46 55 right.bracket 93 48 semicolon 59 51 slash 47 56 space 32 44 tab 258 43 "
            + "left.alt 342 226 left.control 341 224 left.shift 340 225 left.win 343 227 right.alt 346 230 "
            + "right.control 345 228 right.shift 344 229 right.win 347 231 enter 257 40 escape 256 41 backspace 259 42 "
            + "delete 261 76 end 269 77 home 268 74 insert 260 73 page.down 267 78 page.up 266 75 caps.lock 280 57 "
            + "pause 284 72 scroll.lock 281 71 menu 348 118 print.screen 283 70 world.1 161 100 world.2 162 50 "
            + "keypad.period - 99 application - 101 power - 102 execute - 116 help - 117 select - 119 stop - 120 again - 121 "
            + "undo - 122 cut - 123 copy - 124 paste - 125 find - 126 mute - 127 volume.up - 128 volume.down - 129 "
            + "keypad.comma - 133 keypad.equals.as400 - 134 international1 - 135 international2 - 136 international3 - 137 "
            + "international4 - 138 international5 - 139 international6 - 140 international7 - 141 international8 - 142 "
            + "international9 - 143 lang1 - 144 lang2 - 145 lang3 - 146 lang4 - 147 lang5 - 148 lang6 - 149 lang7 - 150 "
            + "lang8 - 151 lang9 - 152 alternate.erase - 153 sys.req - 154 cancel - 155 clear - 156 prior - 157 enter2 - 158 "
            + "separator - 159 out - 160 oper - 161 clear.again - 162 crsel - 163 exsel - 164 keypad.00 - 176 keypad.000 - 177 "
            + "thousands.separator - 178 decimal.separator - 179 currency.unit - 180 currency.subunit - 181 "
            + "keypad.left.parenthesis - 182 keypad.right.parenthesis - 183 keypad.left.brace - 184 keypad.right.brace - 185 "
            + "keypad.tab - 186 keypad.backspace - 187 keypad.a - 188 keypad.b - 189 keypad.c - 190 keypad.d - 191 "
            + "keypad.e - 192 keypad.f - 193 keypad.xor - 194 keypad.power - 195 keypad.percent - 196 keypad.less - 197 "
            + "keypad.greater - 198 keypad.ampersand - 199 keypad.double.ampersand - 200 keypad.vertical.bar - 201 "
            + "keypad.double.vertical.bar - 202 keypad.colon - 203 keypad.hash - 204 keypad.space - 205 keypad.at - 206 "
            + "keypad.exclamation - 207 keypad.memory.store - 208 keypad.memory.recall - 209 keypad.memory.clear - 210 "
            + "keypad.memory.add - 211 keypad.memory.subtract - 212 keypad.memory.multiply - 213 keypad.memory.divide - 214 "
            + "keypad.plus.minus - 215 keypad.clear - 216 keypad.clear.entry - 217 keypad.binary - 218 keypad.octal - 219 "
            + "keypad.hexadecimal - 221 mode - 257 sleep - 258 wake - 259 channel.up - 260 channel.down - 261 media.play - 262 "
            + "media.pause - 263 media.record - 264 media.fast.forward - 265 media.rewind - 266 media.next.track - 267 "
            + "media.previous.track - 268 media.stop - 269 media.eject - 270 media.play.pause - 271 media.select - 272 "
            + "ac.new - 273 ac.open - 274 ac.close - 275 ac.exit - 276 ac.save - 277 ac.print - 278 ac.properties - 279 "
            + "ac.search - 280 ac.home - 281 ac.back - 282 ac.forward - 283 ac.stop - 284 ac.refresh - 285 ac.bookmarks - 286 "
            + "soft.left - 287 soft.right - 288 call - 289 end.call - 290";

    private final int kind, code;

    private FullscreenKey(int kind, int code) {
        this.kind = kind;
        this.code = code;
    }

    /** saved: the text behind "key_key.fullscreen:", null when there is none. sdl: Minecraft 26.x counts keys as SDL does. */
    public static FullscreenKey of(String saved, boolean sdl) {
        String s = saved == null ? "key.keyboard.f11" : saved.trim();
        int more = s.indexOf(':'); // NeoForge adds a modifier, which the game does not ask for with this key
        if (more >= 0) {
            s = s.substring(0, more);
        }
        try {
            if (s.startsWith("key.mouse.")) {
                return new FullscreenKey(MOUSE, button(s.substring(10), sdl));
            }
            if (s.startsWith("scancode.") && !sdl) {
                return new FullscreenKey(PLACE, Integer.parseInt(s.substring(9)));
            }
            if (s.startsWith("key.keyboard.")) {
                int k = key(s.substring(13), sdl);
                return new FullscreenKey(k > 0 ? KEY : NONE, k);
            }
        } catch (RuntimeException none) {
            // the game knows no such key either
        }
        return new FullscreenKey(NONE, 0);
    }

    private static int button(String s, boolean sdl) {
        return switch (s) {
            case "left" -> sdl ? 1 : 0;
            case "right" -> sdl ? 3 : 1;
            case "middle" -> 2;
            default -> Integer.parseInt(s) - (sdl ? 0 : 1);
        };
    }

    private static int key(String s, boolean sdl) {
        if (s.equals("unknown")) {
            return 0;
        }
        char c = s.charAt(0);
        if (s.length() == 1 && c >= 'a' && c <= 'z') {
            return sdl ? 4 + c - 'a' : 'A' + c - 'a';
        }
        if (s.length() == 1 && c >= '0' && c <= '9') {
            return sdl ? c == '0' ? 39 : 30 + c - '1' : c;
        }
        if (s.matches("f\\d+")) {
            int n = Integer.parseInt(s.substring(1));
            return !sdl ? 289 + n : n <= 12 ? 57 + n : 91 + n;
        }
        if (s.matches("keypad\\.\\d")) {
            int n = s.charAt(7) - '0';
            return !sdl ? 320 + n : n == 0 ? 98 : 88 + n;
        }
        String[] all = KEYS.split(" ");
        for (int i = 0; i < all.length; i += 3) {
            if (all[i].equals(s)) {
                return Integer.parseInt(all[sdl ? i + 2 : i + 1]);
            }
        }
        return Integer.parseInt(s); // a key without a name: its number
    }

    /** Whether this key was pressed. place: what the system calls the key, for one the window system has no name for (GLFW). */
    public boolean key(int key, int place) {
        return kind == KEY && code == key || kind == PLACE && key == -1 && code == place;
    }

    public boolean mouse(int button) {
        return kind == MOUSE && code == button;
    }
}
