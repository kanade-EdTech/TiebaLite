package com.huanchengfly.tieba.post.fragments;

import android.content.Context;
import android.content.Intent;
import android.view.Menu;

import androidx.appcompat.view.SupportMenuInflater;
import androidx.appcompat.view.menu.MenuBuilder;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.huanchengfly.tieba.post.R;
import com.huanchengfly.tieba.post.activities.HistoryActivity;
import com.huanchengfly.tieba.post.activities.LoginActivity;
import com.huanchengfly.tieba.post.activities.UserActivity;
import com.huanchengfly.tieba.post.activities.UserCollectActivity;
import com.huanchengfly.tieba.post.models.database.Account;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;

/** Routing tests never log in, write account records, or send network requests. */
@RunWith(AndroidJUnit4.class)
public class LibraryFragmentTest {
    private final Context context = ApplicationProvider.getApplicationContext();

    @Test
    public void entriesKeepRequestedOrder() {
        Menu menu = new MenuBuilder(context);
        new SupportMenuInflater(context).inflate(R.menu.menu_library, menu);
        assertEquals(4, menu.size());
        int[] expected = {R.id.library_history, R.id.library_collect,
                R.id.library_threads, R.id.library_replies};
        for (int index = 0; index < expected.length; index++) {
            assertEquals(expected[index], menu.getItem(index).getItemId());
        }
    }

    @Test
    public void historyDoesNotRequireAnAccount() {
        assertTarget(HistoryActivity.class,
                LibraryFragment.createEntryIntent(context, R.id.library_history, null));
    }

    @Test
    public void accountEntriesOpenLoginWhenLoggedOut() {
        for (int entry : new int[]{R.id.library_collect, R.id.library_threads, R.id.library_replies}) {
            assertTarget(LoginActivity.class, LibraryFragment.createEntryIntent(context, entry, null));
        }
    }

    @Test
    public void collectionsOpenExistingCollectionPage() {
        assertTarget(UserCollectActivity.class, LibraryFragment.createEntryIntent(context,
                R.id.library_collect, new Account().setUid("12345")));
    }

    @Test
    public void threadsAndRepliesUseCurrentAccountAndCorrectTab() {
        Account account = new Account().setUid("12345");
        Intent threads = LibraryFragment.createEntryIntent(context, R.id.library_threads, account);
        Intent replies = LibraryFragment.createEntryIntent(context, R.id.library_replies, account);
        assertTarget(UserActivity.class, threads);
        assertTarget(UserActivity.class, replies);
        assertEquals("12345", threads.getStringExtra(UserActivity.EXTRA_UID));
        assertEquals("12345", replies.getStringExtra(UserActivity.EXTRA_UID));
        assertEquals(UserActivity.TAB_THREAD, threads.getIntExtra(UserActivity.EXTRA_TAB, -1));
        assertEquals(UserActivity.TAB_REPLY, replies.getIntExtra(UserActivity.EXTRA_TAB, -1));
        // Route construction must not retain the previous account after switching.
        Intent switched = LibraryFragment.createEntryIntent(context, R.id.library_threads,
                new Account().setUid("67890"));
        assertEquals("67890", switched.getStringExtra(UserActivity.EXTRA_UID));
    }

    @Test
    public void missingUidOpensLoginInsteadOfAnEmptyProfile() {
        for (int entry : new int[]{R.id.library_threads, R.id.library_replies}) {
            assertTarget(LoginActivity.class,
                    LibraryFragment.createEntryIntent(context, entry, new Account()));
        }
    }

    @Test(expected = IllegalArgumentException.class)
    public void unknownEntryIsRejected() {
        LibraryFragment.createEntryIntent(context, -1, null);
    }

    private void assertTarget(Class<?> expected, Intent intent) {
        assertEquals(expected.getName(), intent.getComponent().getClassName());
    }
}
