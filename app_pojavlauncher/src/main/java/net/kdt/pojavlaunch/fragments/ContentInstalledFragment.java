package net.kdt.pojavlaunch.fragments;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.nexa.ContentStore;
import net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles;
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Lista pobranych modów lub paczek tekstur dla aktualnej wersji gry: włączanie, wyłączanie, usuwanie.
 */
public class ContentInstalledFragment extends Fragment {

    public static final String TAG = "ContentInstalledFragment";
    private static final String ARG_KIND = "kind";

    private String mKind = ContentStore.KIND_MOD;
    private File mGameDir;
    private File mDir;
    private TextView mEmptyText;
    private ItemAdapter mAdapter;

    public ContentInstalledFragment() {
        super(R.layout.fragment_content_installed);
    }

    public static Bundle args(String kind) {
        Bundle bundle = new Bundle();
        bundle.putString(ARG_KIND, kind);
        return bundle;
    }

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        Bundle arguments = getArguments();
        if (arguments != null) mKind = arguments.getString(ARG_KIND, ContentStore.KIND_MOD);

        LauncherProfiles.load();
        MinecraftProfile profile = LauncherProfiles.getCurrentProfile();
        mGameDir = Tools.getGameDirPath(profile);
        ContentStore.activate(mGameDir, mKind, ContentStore.keyFor(profile));
        mDir = ContentStore.liveDir(mGameDir, mKind);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        TextView title = view.findViewById(R.id.content_installed_title);
        title.setText(ContentStore.KIND_MOD.equals(mKind)
                ? R.string.nexa_installed_title_mods : R.string.nexa_installed_title_packs);
        mEmptyText = view.findViewById(R.id.content_installed_empty);
        RecyclerView list = view.findViewById(R.id.content_installed_list);
        list.setLayoutManager(new LinearLayoutManager(getContext()));
        mAdapter = new ItemAdapter();
        list.setAdapter(mAdapter);
        refresh();
    }

    private void refresh() {
        List<ContentStore.Item> items = ContentStore.list(mDir, mKind);
        mAdapter.setItems(items);
        mEmptyText.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void onToggle(ContentStore.Item item) {
        try {
            ContentStore.toggle(mDir, mGameDir, mKind, item.file);
        } catch (IOException e) {
            Toast.makeText(requireContext(), getString(R.string.nexa_toggle_error) + ": " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
        refresh();
    }

    private void onDelete(ContentStore.Item item) {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.nexa_delete_title)
                .setMessage(getString(R.string.nexa_delete_message) + "\n" + item.title)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    try {
                        ContentStore.delete(mDir, mGameDir, mKind, item.file);
                    } catch (IOException e) {
                        Toast.makeText(requireContext(), getString(R.string.nexa_toggle_error) + ": " + e.getMessage(),
                                Toast.LENGTH_LONG).show();
                    }
                    refresh();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private class ItemAdapter extends RecyclerView.Adapter<ItemAdapter.Holder> {
        private List<ContentStore.Item> mItems = new ArrayList<>();

        void setItems(List<ContentStore.Item> items) {
            mItems = items;
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_content_installed, parent, false);
            return new Holder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            final ContentStore.Item item = mItems.get(position);
            holder.title.setText(item.title);
            holder.sub.setText(String.format(Locale.US, "%s · %.1f MB", item.file, item.size / 1048576.0));
            holder.toggle.setOnCheckedChangeListener(null);
            holder.toggle.setChecked(item.enabled);
            holder.toggle.setOnCheckedChangeListener((button, checked) -> onToggle(item));
            holder.delete.setOnClickListener(v -> onDelete(item));
        }

        @Override
        public int getItemCount() {
            return mItems.size();
        }

        class Holder extends RecyclerView.ViewHolder {
            final TextView title;
            final TextView sub;
            final Switch toggle;
            final ImageButton delete;

            Holder(@NonNull View itemView) {
                super(itemView);
                title = itemView.findViewById(R.id.content_item_title);
                sub = itemView.findViewById(R.id.content_item_sub);
                toggle = itemView.findViewById(R.id.content_item_toggle);
                delete = itemView.findViewById(R.id.content_item_delete);
            }
        }
    }
}
