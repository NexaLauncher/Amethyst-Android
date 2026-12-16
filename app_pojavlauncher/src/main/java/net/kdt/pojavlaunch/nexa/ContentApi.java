package net.kdt.pojavlaunch.nexa;

import android.content.Context;
import android.widget.Toast;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.kdt.mcgui.ProgressLayout;

import net.kdt.pojavlaunch.PojavApplication;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ApiHandler;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModDownloader;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModLoader;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModpackApi;
import net.kdt.pojavlaunch.modloaders.modpacks.models.Constants;
import net.kdt.pojavlaunch.modloaders.modpacks.models.ModDetail;
import net.kdt.pojavlaunch.modloaders.modpacks.models.ModItem;
import net.kdt.pojavlaunch.modloaders.modpacks.models.SearchFilters;
import net.kdt.pojavlaunch.modloaders.modpacks.models.SearchResult;
import net.kdt.pojavlaunch.progresskeeper.DownloaderProgressWrapper;
import net.kdt.pojavlaunch.utils.GsonJsonUtils;

import java.io.File;
import java.io.IOException;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Wyszukiwanie i instalacja pojedynczych modów lub paczek tekstur z Modrinth.
 * Używa istniejącej listy wyników (ModItemAdapter), ale pobiera pliki do folderu gry,
 * a nie instaluje paczek modów.
 */
public class ContentApi implements ModpackApi {
    private static final String API_URL = "https://api.modrinth.com/v2";

    private static class FileMeta {
        String filename;
        String url;
        String sha1;
        int size;
        final List<String> requiredDeps = new ArrayList<>();
    }

    private static class ContentSearchResult extends SearchResult {
        int previousOffset;
    }

    private final ApiHandler mApi = new ApiHandler(API_URL);
    private final String mKind;
    private final File mGameDir;
    private final String mLoader;
    private volatile String mMcVersion;
    private final Map<String, FileMeta> mFiles = Collections.synchronizedMap(new HashMap<String, FileMeta>());

    /**
     * @param kind    ContentStore.KIND_MOD albo ContentStore.KIND_PACK
     * @param gameDir folder gry aktualnej instalacji
     * @param loader  fabric, quilt, forge lub neoforge (dla modów); null dla paczek tekstur
     */
    public ContentApi(String kind, File gameDir, String loader) {
        this.mKind = kind;
        this.mGameDir = gameDir;
        this.mLoader = loader;
    }

    private boolean isMod() {
        return ContentStore.KIND_MOD.equals(mKind);
    }

    @Override
    public SearchResult searchMod(SearchFilters searchFilters, SearchResult previousPageResult) {
        ContentSearchResult prev = (ContentSearchResult) previousPageResult;
        mMcVersion = (searchFilters.mcVersion != null && !searchFilters.mcVersion.isEmpty())
                ? searchFilters.mcVersion : null;

        if (prev != null && prev.previousOffset >= prev.totalResultCount) {
            ContentSearchResult empty = new ContentSearchResult();
            empty.results = new ModItem[0];
            empty.totalResultCount = prev.totalResultCount;
            empty.previousOffset = prev.previousOffset;
            return empty;
        }

        StringBuilder facets = new StringBuilder("[");
        facets.append("[\"project_type:").append(mKind).append("\"]");
        if (mMcVersion != null) facets.append(",[\"versions:").append(mMcVersion).append("\"]");
        if (isMod() && mLoader != null) facets.append(",[\"categories:").append(mLoader).append("\"]");
        facets.append("]");

        HashMap<String, Object> params = new HashMap<>();
        params.put("facets", facets.toString());
        params.put("query", searchFilters.name == null ? "" : searchFilters.name);
        params.put("limit", 30);
        params.put("index", "relevance");
        if (prev != null) params.put("offset", prev.previousOffset);

        JsonObject response = mApi.get("search", params, JsonObject.class);
        if (response == null) return null;
        JsonArray hits = response.getAsJsonArray("hits");
        if (hits == null) return null;

        ModItem[] items = new ModItem[hits.size()];
        for (int i = 0; i < hits.size(); i++) {
            JsonObject hit = hits.get(i).getAsJsonObject();
            String icon = GsonJsonUtils.getStringSafe(hit, "icon_url");
            items[i] = new ModItem(
                    Constants.SOURCE_MODRINTH,
                    false,
                    hit.get("project_id").getAsString(),
                    hit.get("title").getAsString(),
                    hit.get("description").getAsString(),
                    icon == null ? "" : icon
            );
        }
        ContentSearchResult result = prev == null ? new ContentSearchResult() : prev;
        result.previousOffset += hits.size();
        result.results = items;
        result.totalResultCount = response.get("total_hits").getAsInt();
        return result;
    }

    private HashMap<String, Object> versionQuery() {
        HashMap<String, Object> query = new HashMap<>();
        if (mMcVersion != null) query.put("game_versions", "[\"" + mMcVersion + "\"]");
        if (isMod() && mLoader != null) query.put("loaders", "[\"" + mLoader + "\"]");
        return query;
    }

    private static JsonObject pickFile(JsonArray files) {
        if (files == null || files.size() == 0) return null;
        for (JsonElement el : files) {
            JsonObject f = el.getAsJsonObject();
            if (f.has("primary") && f.get("primary").getAsBoolean()) return f;
        }
        return files.get(0).getAsJsonObject();
    }

    private static FileMeta fileMetaOf(JsonObject version) {
        JsonObject file = pickFile(version.getAsJsonArray("files"));
        if (file == null) return null;
        FileMeta fm = new FileMeta();
        fm.filename = file.get("filename").getAsString();
        fm.url = file.get("url").getAsString();
        fm.size = file.has("size") ? file.get("size").getAsInt() : 0;
        JsonObject hashes = file.has("hashes") && file.get("hashes").isJsonObject() ? file.getAsJsonObject("hashes") : null;
        fm.sha1 = (hashes != null && hashes.has("sha1")) ? hashes.get("sha1").getAsString() : null;
        JsonArray depArr = version.getAsJsonArray("dependencies");
        if (depArr != null) {
            for (JsonElement el : depArr) {
                JsonObject d = el.getAsJsonObject();
                String type = GsonJsonUtils.getStringSafe(d, "dependency_type");
                String pid = GsonJsonUtils.getStringSafe(d, "project_id");
                if ("required".equals(type) && pid != null) fm.requiredDeps.add(pid);
            }
        }
        return fm;
    }

    @Override
    public ModDetail getModDetails(ModItem item) {
        JsonArray response = mApi.get("project/" + item.id + "/version", versionQuery(), JsonArray.class);
        if (response == null || response.size() == 0) return null;

        int n = response.size();
        String[] names = new String[n];
        String[] ids = new String[n];
        String[] mcNames = new String[n];
        String[] urls = new String[n];
        String[] hashes = new String[n];
        ModDetail.Dependencies[][] deps = new ModDetail.Dependencies[n][];

        for (int i = 0; i < n; i++) {
            JsonObject version = response.get(i).getAsJsonObject();
            FileMeta fm = fileMetaOf(version);
            if (fm == null) return null;
            String name = GsonJsonUtils.getStringSafe(version, "name");
            if (name == null) name = GsonJsonUtils.getStringSafe(version, "version_number");
            names[i] = name == null ? "?" : name;
            ids[i] = version.get("id").getAsString();
            JsonArray gameVersions = version.getAsJsonArray("game_versions");
            mcNames[i] = (gameVersions != null && gameVersions.size() > 0) ? gameVersions.get(0).getAsString() : "?";
            urls[i] = fm.url;
            hashes[i] = fm.sha1;
            deps[i] = new ModDetail.Dependencies[0];
            mFiles.put(ids[i], fm);
        }
        return new ModDetail(item, names, ids, mcNames, urls, hashes, deps);
    }

    @Override
    public void handleInstallation(Context context, ModDetail modDetail, int selectedVersion) {
        // Ustawiamy postęp od razu, żeby nie dało się uruchomić dwóch instalacji naraz
        ProgressLayout.setProgress(ProgressLayout.INSTALL_MODPACK, 0, R.string.global_waiting);
        PojavApplication.sExecutorService.execute(() -> {
            try {
                int count = installVersion(modDetail, selectedVersion);
                Tools.runOnUiThread(() -> Toast.makeText(context,
                        context.getString(R.string.nexa_installed_toast, modDetail.title, count),
                        Toast.LENGTH_LONG).show());
            } catch (IOException e) {
                Tools.showErrorRemote(context, R.string.nexa_install_failed, e);
            } finally {
                ProgressLayout.clearProgress(ProgressLayout.INSTALL_MODPACK);
            }
        });
    }

    private int installVersion(ModDetail detail, int selected) throws IOException {
        if (selected < 0 || selected >= detail.versionIds.length) throw new IOException("Nie wybrano wersji");
        FileMeta main = mFiles.get(detail.versionIds[selected]);
        if (main == null) throw new IOException("Brak danych tej wersji");

        File dir = ContentStore.liveDir(mGameDir, mKind);
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("Nie można utworzyć folderu " + dir);

        ModDownloader downloader = new ModDownloader(dir);
        downloader.submitDownload(main.size, main.filename, main.sha1, main.url);

        // wymagane zależności modów (np. Fabric API)
        List<String[]> extra = new ArrayList<>();
        if (isMod()) {
            Set<String> seen = new HashSet<>();
            seen.add(detail.id);
            for (String depId : main.requiredDeps) {
                if (!seen.add(depId)) continue;
                if (ContentStore.hasProject(dir, depId)) continue;
                FileMeta dep = resolveLatest(depId);
                if (dep == null) continue;
                downloader.submitDownload(dep.size, dep.filename, dep.sha1, dep.url);
                extra.add(new String[]{dep.filename, projectTitle(depId), depId});
            }
        }

        downloader.awaitFinish(new DownloaderProgressWrapper(
                R.string.modpack_download_downloading_mods, ProgressLayout.INSTALL_MODPACK));

        ContentStore.recordMeta(dir, main.filename, detail.title, detail.id);
        for (String[] e : extra) ContentStore.recordMeta(dir, e[0], e[1], e[2]);
        if (!isMod()) ContentStore.setPackInOptions(mGameDir, main.filename, true);
        return 1 + extra.size();
    }

    private FileMeta resolveLatest(String projectId) {
        JsonArray response = mApi.get("project/" + projectId + "/version", versionQuery(), JsonArray.class);
        if (response == null || response.size() == 0) return null;
        return fileMetaOf(response.get(0).getAsJsonObject());
    }

    private String projectTitle(String projectId) {
        JsonObject project = mApi.get("project/" + projectId, JsonObject.class);
        if (project != null) {
            String title = GsonJsonUtils.getStringSafe(project, "title");
            if (title != null) return title;
        }
        return projectId;
    }

    @Override
    public ModLoader installMod(ModDetail modDetail, int selectedVersion) throws IOException {
        throw new IOException("Ta operacja nie jest obsługiwana dla pojedynczych plików");
    }

    @Override
    public ModLoader importModpack(File modpackFile) throws IOException, NoSuchAlgorithmException {
        throw new IOException("Ta operacja nie jest obsługiwana dla pojedynczych plików");
    }
}
