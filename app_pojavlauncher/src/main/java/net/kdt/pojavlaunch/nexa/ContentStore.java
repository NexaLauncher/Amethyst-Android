package net.kdt.pojavlaunch.nexa;

import androidx.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Mody i paczki tekstur zapisane osobno dla każdej wersji gry.
 * Aktywna zawartość leży w folderze gry (mods / resourcepacks), a zawartość innych wersji
 * jest odkładana do nexa-store/[rodzaj]/[wersja] i wraca po przełączeniu na tę wersję.
 */
public final class ContentStore {
    public static final String KIND_MOD = "mod";
    public static final String KIND_PACK = "resourcepack";
    private static final String META_FILE = ".nexa-meta.json";

    private ContentStore() {}

    public static class Item {
        public String file;
        public boolean enabled;
        public String title;
        public String projectId;
        public long size;
    }

    public static File liveDir(File gameDir, String kind) {
        return new File(gameDir, KIND_MOD.equals(kind) ? "mods" : "resourcepacks");
    }

    public static String keyFor(@Nullable MinecraftProfile profile) {
        String id = profile == null ? null : profile.lastVersionId;
        if (id == null || id.isEmpty()) return "unknown";
        return id.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    /** Wersja Minecrafta z identyfikatora wersji profilu, albo null, gdy nie da się jej ustalić. */
    @Nullable
    public static String mcVersionOf(@Nullable String versionId) {
        if (versionId == null) return null;
        String candidate = versionId;
        if (versionId.startsWith("fabric-loader-") || versionId.startsWith("quilt-loader-")) {
            int i = versionId.lastIndexOf('-');
            candidate = i > 0 ? versionId.substring(i + 1) : null;
        } else {
            int dash = versionId.indexOf('-');
            if (dash > 0) candidate = versionId.substring(0, dash);
        }
        if (candidate != null && candidate.matches("^\\d+\\.\\d+(\\.\\d+)?$")) return candidate;
        return null;
    }

    public static String loaderOf(@Nullable String versionId) {
        if (versionId == null) return "vanilla";
        String v = versionId.toLowerCase(Locale.ROOT);
        if (v.startsWith("fabric-loader-")) return "fabric";
        if (v.startsWith("quilt-loader-")) return "quilt";
        if (v.contains("neoforge")) return "neoforge";
        if (v.contains("forge")) return "forge";
        return "vanilla";
    }

    // ---------- proste operacje na plikach ----------

    @Nullable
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

    private static void writeText(File f, String text) {
        File parent = f.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try (OutputStream out = new FileOutputStream(f)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
        }
    }

    private static void moveAll(File from, File to) {
        File[] children = from.listFiles();
        if (children == null) return;
        if (!to.exists()) to.mkdirs();
        for (File c : children) {
            File dest = new File(to, c.getName());
            if (dest.exists()) continue;
            c.renameTo(dest);
        }
    }

    // ---------- przełączanie zawartości między wersjami ----------

    public static synchronized void activate(File gameDir, String kind, String key) {
        File live = liveDir(gameDir, kind);
        File storeRoot = new File(new File(gameDir, "nexa-store"), kind);
        File marker = new File(storeRoot, ".active");
        String active = readText(marker);
        if (!live.exists()) live.mkdirs();
        if (key.equals(active)) return;
        storeRoot.mkdirs();
        if (active != null && !active.isEmpty()) {
            moveAll(live, new File(storeRoot, active));
        }
        // gdy nie było znacznika, obecna zawartość folderu zostaje przypisana do tej wersji
        File target = new File(storeRoot, key);
        if (target.exists()) moveAll(target, live);
        writeText(marker, key);
    }

    public static void activateForProfile(@Nullable MinecraftProfile profile) {
        if (profile == null) return;
        File gameDir = Tools.getGameDirPath(profile);
        String key = keyFor(profile);
        activate(gameDir, KIND_MOD, key);
        activate(gameDir, KIND_PACK, key);
    }

    // ---------- metadane (tytuły, projekty) ----------

    private static JsonObject readMeta(File dir) {
        String text = readText(new File(dir, META_FILE));
        if (text != null) {
            try {
                JsonObject o = Tools.GLOBAL_GSON.fromJson(text, JsonObject.class);
                if (o != null) return o;
            } catch (Exception ignored) {
            }
        }
        return new JsonObject();
    }

    private static void writeMeta(File dir, JsonObject meta) {
        writeText(new File(dir, META_FILE), Tools.GLOBAL_GSON.toJson(meta));
    }

    public static boolean hasProject(File dir, String projectId) {
        JsonObject meta = readMeta(dir);
        for (Map.Entry<String, JsonElement> e : meta.entrySet()) {
            if (!e.getValue().isJsonObject()) continue;
            JsonObject o = e.getValue().getAsJsonObject();
            if (o.has("projectId") && projectId.equals(o.get("projectId").getAsString())
                    && (new File(dir, e.getKey()).exists() || new File(dir, e.getKey() + ".disabled").exists())) {
                return true;
            }
        }
        return false;
    }

    public static void recordMeta(File dir, String file, @Nullable String title, @Nullable String projectId) {
        JsonObject meta = readMeta(dir);
        if (projectId != null) {
            List<String> toRemove = new ArrayList<>();
            for (Map.Entry<String, JsonElement> e : meta.entrySet()) {
                if (e.getKey().equals(file) || !e.getValue().isJsonObject()) continue;
                JsonObject o = e.getValue().getAsJsonObject();
                if (o.has("projectId") && projectId.equals(o.get("projectId").getAsString())) {
                    toRemove.add(e.getKey());
                }
            }
            for (String name : toRemove) {
                new File(dir, name).delete();
                new File(dir, name + ".disabled").delete();
                meta.remove(name);
            }
        }
        JsonObject entry = new JsonObject();
        entry.addProperty("title", title == null ? file : title);
        if (projectId != null) entry.addProperty("projectId", projectId);
        meta.add(file, entry);
        writeMeta(dir, meta);
    }

    // ---------- lista, włączanie, usuwanie ----------

    public static List<Item> list(File dir, String kind) {
        String ext = KIND_MOD.equals(kind) ? ".jar" : ".zip";
        JsonObject meta = readMeta(dir);
        List<Item> out = new ArrayList<>();
        File[] files = dir.listFiles();
        if (files == null) return out;
        for (File f : files) {
            String n = f.getName();
            String base;
            boolean enabled;
            if (n.endsWith(ext)) {
                base = n;
                enabled = true;
            } else if (n.endsWith(ext + ".disabled")) {
                base = n.substring(0, n.length() - ".disabled".length());
                enabled = false;
            } else {
                continue;
            }
            Item it = new Item();
            it.file = base;
            it.enabled = enabled;
            it.size = f.length();
            it.title = base;
            it.projectId = null;
            if (meta.has(base) && meta.get(base).isJsonObject()) {
                JsonObject o = meta.getAsJsonObject(base);
                if (o.has("title")) it.title = o.get("title").getAsString();
                if (o.has("projectId")) it.projectId = o.get("projectId").getAsString();
            }
            out.add(it);
        }
        Collections.sort(out, new Comparator<Item>() {
            @Override
            public int compare(Item a, Item b) {
                return a.title.compareToIgnoreCase(b.title);
            }
        });
        return out;
    }

    private static void checkName(String file) throws IOException {
        if (file == null || file.isEmpty() || file.contains("/") || file.contains("\\") || file.equals("..")) {
            throw new IOException("Zła nazwa pliku");
        }
    }

    /** Zwraca true, jeśli po przełączeniu plik jest włączony. */
    public static boolean toggle(File dir, File gameDir, String kind, String file) throws IOException {
        checkName(file);
        File on = new File(dir, file);
        File off = new File(dir, file + ".disabled");
        boolean nowOn;
        if (on.exists()) {
            if (!on.renameTo(off)) throw new IOException("Nie można zmienić nazwy pliku");
            nowOn = false;
        } else if (off.exists()) {
            if (!off.renameTo(on)) throw new IOException("Nie można zmienić nazwy pliku");
            nowOn = true;
        } else {
            throw new IOException("Nie ma takiego pliku");
        }
        if (KIND_PACK.equals(kind)) setPackInOptions(gameDir, file, nowOn);
        return nowOn;
    }

    public static void delete(File dir, File gameDir, String kind, String file) throws IOException {
        checkName(file);
        new File(dir, file).delete();
        new File(dir, file + ".disabled").delete();
        JsonObject meta = readMeta(dir);
        if (meta.has(file)) {
            meta.remove(file);
            writeMeta(dir, meta);
        }
        if (KIND_PACK.equals(kind)) setPackInOptions(gameDir, file, false);
    }

    /** Włącza lub wyłącza paczkę tekstur w options.txt gry (sama się nie włączy). */
    public static void setPackInOptions(File gameDir, String file, boolean on) {
        File f = new File(gameDir, "options.txt");
        String text = readText(f);
        if (text == null) text = "";
        String entry = "file/" + file;
        String prefix = "resourcePacks:";
        String[] lines = text.split("\n", -1);
        int idx = -1;
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].startsWith(prefix)) {
                idx = i;
                break;
            }
        }
        JsonArray arr = new JsonArray();
        if (idx >= 0) {
            try {
                JsonArray old = Tools.GLOBAL_GSON.fromJson(lines[idx].substring(prefix.length()), JsonArray.class);
                if (old != null) {
                    for (JsonElement e : old) {
                        if (!(e.isJsonPrimitive() && entry.equals(e.getAsString()))) arr.add(e);
                    }
                }
            } catch (Exception ignored) {
            }
        } else {
            arr.add(new JsonPrimitive("vanilla"));
        }
        if (on) arr.add(new JsonPrimitive(entry));
        String line = prefix + arr.toString();

        StringBuilder sb = new StringBuilder();
        if (idx >= 0) {
            for (int i = 0; i < lines.length; i++) {
                if (i > 0) sb.append("\n");
                sb.append(i == idx ? line : lines[i]);
            }
        } else {
            sb.append(text);
            if (text.length() > 0 && !text.endsWith("\n")) sb.append("\n");
            sb.append(line).append("\n");
        }
        writeText(f, sb.toString());
    }
}
