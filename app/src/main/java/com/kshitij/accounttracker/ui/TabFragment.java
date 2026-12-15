package com.kshitij.accounttracker.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.kshitij.accounttracker.App;
import com.kshitij.accounttracker.R;
import com.kshitij.accounttracker.data.Snapshot;

/** A bottom-navigation tab: loads a {@link Snapshot} in the background and renders cards. */
public abstract class TabFragment extends Fragment {
    protected LinearLayout content;
    protected Snapshot snap;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle state) {
        View v = inflater.inflate(R.layout.fragment_scroll, container, false);
        content = v.findViewById(R.id.content);
        return v;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        if (App.lock(requireContext()).isUnlocked()) refresh();
    }

    public void refresh() {
        Activity a = getActivity();
        if (a == null || content == null) return;
        Bg.run(a, () -> Snapshot.load(a.getApplicationContext()), s -> {
            if (!isAdded() || content == null) return;
            snap = s;
            if (clearOnRender()) content.removeAllViews();
            render(s);
        });
    }

    protected boolean clearOnRender() {
        return true;
    }

    protected abstract void render(Snapshot s);

    public abstract String title();

    public boolean hasFab() {
        return true;
    }

    public void onFab() {
        startActivity(new Intent(getActivity(), EditTransactionActivity.class));
    }

    protected MainActivity main() {
        return (MainActivity) getActivity();
    }
}
