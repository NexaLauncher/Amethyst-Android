package net.kdt.pojavlaunch.fragments;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.math.MathUtils;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.modloaders.modpacks.ModItemAdapter;
import net.kdt.pojavlaunch.modloaders.modpacks.models.SearchFilters;
import net.kdt.pojavlaunch.nexa.ContentApi;
import net.kdt.pojavlaunch.nexa.ContentStore;
import net.kdt.pojavlaunch.profiles.VersionSelectorDialog;
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper;
import net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles;
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile;

import java.io.File;

/**
 * Ekran Mody / Paczki tekstur: wyszukiwarka Modrinth z instalacją do folderu gry.
 */
public class ContentSearchFragment extends Fragment implements ModItemAdapter.SearchResultCallback {

    public static final String TAG = "ContentSearchFragment";
    private static final String ARG_KIND = "kind";
    private static final String ARG_QUERY = "query";

    private View mOverlay;
    private float mOverlayTopCache;

    private final RecyclerView.OnScrollListener mOverlayPositionListener = new RecyclerView.OnScrollListener() {
        @Override
        public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
            mOverlay.setY(MathUtils.clamp(mOverlay.getY() - dy, -mOverlay.getHeight(), mOverlayTopCache));
        }
    };

    private EditText mSearchEditText;
    private ImageButton mFilterButton;
    private RecyclerView mRecyclerview;
    private ModItemAdapter mModItemAdapter;
    private ProgressBar mSearchProgressBar;
    private TextView mStatusTextView;
    private ColorStateList mDefaultTextColor;

    private ContentApi mApi;
    private String mKind = ContentStore.KIND_MOD;
    private String mProfileName = "";
    private String mMcVersion;
    private String mLoader = "vanilla";
    private String mInitialQuery;

    private final SearchFilters mSearchFilters;

    public ContentSearchFragment() {
        super(R.layout.fragment_content_search);
        mSearchFilters = new SearchFilters();
        mSearchFilters.isModpack = false;
    }

    public static Bundle args(String kind) {
        return args(kind, null);
    }

    /** Ekran z od razu wpisanym zapytaniem (np. "Cosmetica" dla akcesoriów). */
    public static Bundle args(String kind, @Nullable String query) {
        Bundle bundle = new Bundle();
        bundle.putString(ARG_KIND, kind);
        if (query != null) bundle.putString(ARG_QUERY, query);
        return bundle;
    }

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        Bundle arguments = getArguments();
        if (arguments != null) {
            mKind = arguments.getString(ARG_KIND, ContentStore.KIND_MOD);
            mInitialQuery = arguments.getString(ARG_QUERY, null);
        }

        LauncherProfiles.load();
        MinecraftProfile profile = LauncherProfiles.getCurrentProfile();
        File gameDir = Tools.getGameDirPath(profile);
        mProfileName = profile.name == null ? "" : profile.name;
        mMcVersion = ContentStore.mcVersionOf(profile.lastVersionId);
        mLoader = ContentStore.loaderOf(profile.lastVersionId);
        ContentStore.activate(gameDir, mKind, ContentStore.keyFor(profile));

        String loaderForSearch = null;
        if (ContentStore.KIND_MOD.equals(mKind)) {
            loaderForSearch = "vanilla".equals(mLoader) ? "fabric" : mLoader;
        }
        mApi = new ContentApi(mKind, gameDir, loaderForSearch);
        mSearchFilters.mcVersion = mMcVersion;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        mModItemAdapter = new ModItemAdapter(getResources(), mApi, this);
        ProgressKeeper.addTaskCountListener(mModItemAdapter);
        mOverlayTopCache = getResources().getDimension(R.dimen.fragment_padding_medium);

        mOverlay = view.findViewById(R.id.search_mod_overlay);
        mSearchEditText = view.findViewById(R.id.search_mod_edittext);
        mSearchProgressBar = view.findViewById(R.id.search_mod_progressbar);
        mRecyclerview = view.findViewById(R.id.search_mod_list);
        mStatusTextView = view.findViewById(R.id.search_mod_status_text);
        mFilterButton = view.findViewById(R.id.search_mod_filter);
        TextView contextText = view.findViewById(R.id.content_context_text);
        Button installedButton = view.findViewById(R.id.content_installed_button);

        mDefaultTextColor = mStatusTextView.getTextColors();

        boolean isMod = ContentStore.KIND_MOD.equals(mKind);
        mSearchEditText.setHint(isMod ? R.string.nexa_hint_search_mods : R.string.nexa_hint_search_packs);
        contextText.setText(getString(R.string.nexa_context_format,
                mProfileName, mMcVersion == null ? "?" : mMcVersion, mLoader));

        mRecyclerview.setLayoutManager(new LinearLayoutManager(getContext()));
        mRecyclerview.setAdapter(mModItemAdapter);
        mRecyclerview.addOnScrollListener(mOverlayPositionListener);

        mSearchEditText.setOnEditorActionListener((v, actionId, event) -> {
            searchMods(mSearchEditText.getText().toString());
            mSearchEditText.clearFocus();
            return false;
        });

        mOverlay.post(() -> {
            int overlayHeight = mOverlay.getHeight();
            mRecyclerview.setPadding(mRecyclerview.getPaddingLeft(),
                    mRecyclerview.getPaddingTop() + overlayHeight,
                    mRecyclerview.getPaddingRight(),
                    mRecyclerview.getPaddingBottom());
        });
        mFilterButton.setOnClickListener(v -> displayFilterDialog());
        installedButton.setOnClickListener(v -> Tools.swapFragment(requireActivity(),
                ContentInstalledFragment.class, ContentInstalledFragment.TAG,
                ContentInstalledFragment.args(mKind)));

        if (isMod && "vanilla".equals(mLoader)) {
            Toast.makeText(requireContext(), R.string.nexa_need_loader, Toast.LENGTH_LONG).show();
        } else if (mMcVersion == null) {
            Toast.makeText(requireContext(), R.string.nexa_pick_version, Toast.LENGTH_LONG).show();
        }

        if (mInitialQuery != null && !mInitialQuery.isEmpty()) {
            mSearchEditText.setText(mInitialQuery);
            searchMods(mInitialQuery);
        } else {
            searchMods(null);
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        ProgressKeeper.removeTaskCountListener(mModItemAdapter);
        mRecyclerview.removeOnScrollListener(mOverlayPositionListener);
    }

    @Override
    public void onSearchFinished() {
        mSearchProgressBar.setVisibility(View.GONE);
        mStatusTextView.setVisibility(View.GONE);
    }

    @Override
    public void onSearchError(int error) {
        mSearchProgressBar.setVisibility(View.GONE);
        mStatusTextView.setVisibility(View.VISIBLE);
        switch (error) {
            case ERROR_INTERNAL:
                mStatusTextView.setTextColor(Color.RED);
                mStatusTextView.setText(R.string.nexa_search_error);
                break;
            case ERROR_NO_RESULTS:
                mStatusTextView.setTextColor(mDefaultTextColor);
                mStatusTextView.setText(R.string.nexa_search_no_result);
                break;
        }
    }

    private void searchMods(String name) {
        mSearchProgressBar.setVisibility(View.VISIBLE);
        mSearchFilters.name = name == null ? "" : name;
        mModItemAdapter.performSearchQuery(mSearchFilters);
    }

    private void displayFilterDialog() {
        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setView(R.layout.dialog_mod_filters)
                .create();

        dialog.setOnShowListener(dialogInterface -> {
            TextView mSelectedVersion = dialog.findViewById(R.id.search_mod_selected_mc_version_textview);
            Button mSelectVersionButton = dialog.findViewById(R.id.search_mod_mc_version_button);
            Button mApplyButton = dialog.findViewById(R.id.search_mod_apply_filters);

            assert mSelectVersionButton != null;
            assert mSelectedVersion != null;
            assert mApplyButton != null;

            mSelectVersionButton.setOnClickListener(v -> VersionSelectorDialog.open(v.getContext(), true,
                    (id, snapshot) -> mSelectedVersion.setText(id)));

            mSelectedVersion.setText(mSearchFilters.mcVersion);

            mApplyButton.setOnClickListener(v -> {
                mSearchFilters.mcVersion = mSelectedVersion.getText().toString();
                searchMods(mSearchEditText.getText().toString());
                dialogInterface.dismiss();
            });
        });

        dialog.show();
    }
}
