package com.huanchengfly.tieba.post.fragments;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.MenuItem;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.navigation.NavigationView;
import com.huanchengfly.tieba.post.R;
import com.huanchengfly.tieba.post.activities.HistoryActivity;
import com.huanchengfly.tieba.post.activities.LoginActivity;
import com.huanchengfly.tieba.post.activities.UserActivity;
import com.huanchengfly.tieba.post.activities.UserCollectActivity;
import com.huanchengfly.tieba.post.models.database.Account;
import com.huanchengfly.tieba.post.utils.AccountUtil;

/** Personal reading and posting shortcuts; opening this page makes no network request. */
public class LibraryFragment extends BaseFragment implements NavigationView.OnNavigationItemSelectedListener {
    @Override
    int getLayoutId() {
        return R.layout.fragment_library;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        NavigationView entries = view.findViewById(R.id.library_entries);
        entries.setNavigationItemSelectedListener(this);
    }

    @Override
    public boolean onNavigationItemSelected(@NonNull MenuItem item) {
        // History is local and must remain accessible without an account.
        Account account = item.getItemId() == R.id.library_history
                ? null : AccountUtil.getLoginInfo(getAttachContext());
        startActivity(createEntryIntent(getAttachContext(), item.getItemId(), account));
        return true;
    }

    static Intent createEntryIntent(Context context, int entryId, @Nullable Account account) {
        if (entryId == R.id.library_history) {
            return new Intent(context, HistoryActivity.class);
        }
        if (entryId != R.id.library_collect && entryId != R.id.library_threads
                && entryId != R.id.library_replies) {
            throw new IllegalArgumentException("Unknown library entry: " + entryId);
        }
        if (account == null) {
            return new Intent(context, LoginActivity.class);
        }
        if (entryId == R.id.library_collect) {
            return new Intent(context, UserCollectActivity.class);
        }
        if (TextUtils.isEmpty(account.getUid())) {
            return new Intent(context, LoginActivity.class);
        }
        return new Intent(context, UserActivity.class)
                .putExtra(UserActivity.EXTRA_UID, account.getUid())
                .putExtra(UserActivity.EXTRA_TAB, entryId == R.id.library_threads
                        ? UserActivity.TAB_THREAD : UserActivity.TAB_REPLY);
    }
}
