package net.kdt.pojavlaunch.nexa;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import net.kdt.pojavlaunch.Tools;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Dodaje do szuflady "More" w sterowaniu przyciski dla klawiszy dodanych przez mody
 * (np. menu moda otwierane klawiszem V). Klawisze są odczytywane z options.txt,
 * który gra zapisuje po pierwszym uruchomieniu z modem.
 */
public final class ModKeyButtons {
    private static final String MARK = "nexaMod";
    private static final String DRAWER_NAME = "More";
    private static final int COLUMNS = 4;

    private ModKeyButtons() {}

    /** Nigdy nie przerywa startu gry, błędy są tylko wypisywane. */
    public static void sync(File gameDir) {
        try {
            doSync(gameDir);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static void doSync(File gameDir) throws IOException {
        File control = new File(Tools.CTRLDEF_FILE);
        if (!control.isFile()) return;
        String controlText = readText(control);
        if (controlText == null) return;

        JsonObject root = Tools.GLOBAL_GSON.fromJson(controlText, JsonObject.class);
        if (root == null || !root.has("mDrawerDataList")) return;
        String before = Tools.GLOBAL_GSON.toJson(root);

        JsonObject more = null;
        for (JsonElement e : root.getAsJsonArray("mDrawerDataList")) {
            JsonObject drawer = e.getAsJsonObject();
            JsonObject props = drawer.getAsJsonObject("properties");
            if (props != null && props.has("name") && DRAWER_NAME.equals(props.get("name").getAsString())) {
                more = drawer;
                break;
            }
        }
        if (more == null || !more.has("buttonProperties")) return;

        // zostaw ręczne przyciski, usuń poprzednio dodane automatycznie
        JsonArray kept = new JsonArray();
        Set<Integer> usedKeys = new HashSet<>();
        JsonObject template = null;
        for (JsonElement e : more.getAsJsonArray("buttonProperties")) {
            JsonObject b = e.getAsJsonObject();
            if (b.has(MARK)) continue;
            kept.add(b);
            if (template == null) template = b;
            JsonArray codes = b.getAsJsonArray("keycodes");
            if (codes != null && codes.size() > 0) usedKeys.add(codes.get(0).getAsInt());
        }
        if (template == null) return;

        String optionsText = readText(new File(gameDir, "options.txt"));
        List<String[]> modKeys = ModKeyParser.parse(optionsText);

        int slot = kept.size() + 1; // komórka 0 zajmuje przycisk szuflady
        String templateJson = Tools.GLOBAL_GSON.toJson(template);
        for (String[] key : modKeys) {
            int code = Integer.parseInt(key[1]);
            if (!usedKeys.add(code)) continue; // taki klawisz jest już w szufladzie
            JsonObject nb = Tools.GLOBAL_GSON.fromJson(templateJson, JsonObject.class);
            nb.addProperty("name", key[0]);
            JsonArray codes = new JsonArray();
            codes.add(new JsonPrimitive(code));
            codes.add(new JsonPrimitive(0));
            codes.add(new JsonPrimitive(0));
            codes.add(new JsonPrimitive(0));
            nb.add("keycodes", codes);
            nb.addProperty("isToggle", false);
            nb.addProperty("dynamicX", xExpr(slot % COLUMNS));
            nb.addProperty("dynamicY", yExpr(slot / COLUMNS));
            nb.addProperty(MARK, true);
            kept.add(nb);
            slot++;
        }
        more.add("buttonProperties", kept);

        String after = Tools.GLOBAL_GSON.toJson(root);
        if (!after.equals(before)) writeText(control, after);
    }

    private static String xExpr(int col) {
        return "0 * ${screen_width} + ((px(96.0) / 100.0 * ${preferred_scale}) + ${margin}) * " + col;
    }

    private static String yExpr(int row) {
        return "0 * ${screen_height} + ((px(40.0) / 100.0 * ${preferred_scale}) + ${margin}) * " + row;
    }

    private static String readText(File f) {
        if (!f.isFile()) return null;
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    private static void writeText(File f, String text) throws IOException {
        try (OutputStream out = new FileOutputStream(f)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }
}
