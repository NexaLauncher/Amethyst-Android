package net.kdt.pojavlaunch.nexa;

import java.util.ArrayList;
import java.util.List;

/**
 * Wyciąga z options.txt klawisze dodane przez mody (np. otwieranie menu moda klawiszem V).
 * Czysta logika bez zależności od Androida, dzięki czemu da się ją testować osobno.
 */
public final class ModKeyParser {
    private ModKeyParser() {}

    /** Zwraca listę par {etykieta, kod klawisza GLFW}. */
    public static List<String[]> parse(String optionsText) {
        List<String[]> out = new ArrayList<>();
        if (optionsText == null) return out;
        String[] lines = optionsText.split("\n");
        for (String raw : lines) {
            String line = raw.trim();
            if (!line.startsWith("key_key.")) continue;
            int colon = line.indexOf(':');
            if (colon < 0) continue;
            String name = line.substring("key_key.".length(), colon);
            String value = line.substring(colon + 1).trim();
            // klawisze samej gry nie mają kropki w nazwie (poza hotbar), klawisze modów mają: modid.akcja
            if (!name.contains(".") || name.startsWith("hotbar.")) continue;
            if (!value.startsWith("key.keyboard.")) continue;
            Integer code = keyCode(value.substring("key.keyboard.".length()));
            if (code == null) continue;
            String[] parts = name.split("\\.");
            String label = shorten(parts[0], 9) + "\n" + shorten(parts[parts.length - 1], 9);
            out.add(new String[]{label, String.valueOf(code)});
        }
        return out;
    }

    static String shorten(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }

    /** Nazwa klawisza z Minecrafta (np. "v", "right.shift") na kod GLFW; null, gdy nieznany. */
    static Integer keyCode(String n) {
        if (n.length() == 1) {
            char c = n.charAt(0);
            if (c >= 'a' && c <= 'z') return 65 + (c - 'a');
            if (c >= '0' && c <= '9') return 48 + (c - '0');
        }
        if (n.matches("f([1-9]|1[0-2])")) return 289 + Integer.parseInt(n.substring(1));
        switch (n) {
            case "space": return 32;
            case "apostrophe": return 39;
            case "comma": return 44;
            case "minus": return 45;
            case "period": return 46;
            case "slash": return 47;
            case "semicolon": return 59;
            case "equal": return 61;
            case "left.bracket": return 91;
            case "backslash": return 92;
            case "right.bracket": return 93;
            case "grave.accent": return 96;
            case "escape": return 256;
            case "enter": return 257;
            case "tab": return 258;
            case "backspace": return 259;
            case "insert": return 260;
            case "delete": return 261;
            case "right": return 262;
            case "left": return 263;
            case "down": return 264;
            case "up": return 265;
            case "page.up": return 266;
            case "page.down": return 267;
            case "home": return 268;
            case "end": return 269;
            case "caps.lock": return 280;
            case "scroll.lock": return 281;
            case "num.lock": return 282;
            case "print.screen": return 283;
            case "pause": return 284;
            case "left.shift": return 340;
            case "left.control": return 341;
            case "left.alt": return 342;
            case "left.win": return 343;
            case "right.shift": return 344;
            case "right.control": return 345;
            case "right.alt": return 346;
            case "right.win": return 347;
            case "menu": return 348;
            default: return null;
        }
    }
}
