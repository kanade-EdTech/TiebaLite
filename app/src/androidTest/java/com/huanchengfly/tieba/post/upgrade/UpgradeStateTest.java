package com.huanchengfly.tieba.post.upgrade;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.os.Build;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.huanchengfly.tieba.post.models.database.Account;
import com.huanchengfly.tieba.post.models.database.Draft;
import com.huanchengfly.tieba.post.models.database.History;
import com.huanchengfly.tieba.post.models.database.TopForum;
import com.huanchengfly.tieba.post.utils.AccountUtil;
import com.huanchengfly.tieba.post.utils.HistoryHelper;
import com.huanchengfly.tieba.post.utils.ThemeUtil;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.litepal.LitePal;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/**
 * Use the same test APK against both builds. Keep this class independent of new APIs and R IDs.
 * Run only on a disposable, offline emulator. The second invocation must never re-seed the data.
 */
@RunWith(AndroidJUnit4.class)
public class UpgradeStateTest {
    private static final String ANCHOR = "{\"pid\":\"4015\",\"seeLz\":false}";
    private final Context context = ApplicationProvider.getApplicationContext();

    @Test
    public void installedDataSurvivesReplacement() {
        String step = InstrumentationRegistry.getArguments().getString("upgradeFixture");
        assumeTrue(step != null);
        assertTrue("Use seed or verify", "seed".equals(step) || "verify".equals(step));
        assertTrue("Disposable emulator only", Build.VERSION.SDK_INT >= 26 &&
                ("ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE)));
        ConnectivityManager network = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        assertNull("Disconnect the test emulator first", network.getActiveNetwork());

        SharedPreferences app = context.getSharedPreferences("appData", Context.MODE_PRIVATE);
        SharedPreferences settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE);
        if ("seed".equals(step)) {
            assertTrue("Fresh installation required", AccountUtil.getAllAccounts().isEmpty());
            assertTrue(new HistoryHelper(context).getAll().isEmpty());
            assertTrue(app.getBoolean("first", true));
            assertTrue(app.edit().putBoolean("first", false).putBoolean("notice_dialog", true).commit());
            assertTrue(settings.edit().putString("theme", "purple").putBoolean("collect_thread_see_lz", false)
                    .putBoolean("auto_sign", false).putString("auto_sign_time", "08:17").commit());
            assertTrue(AccountUtil.newAccount(context, sample("900001"), true));
            assertTrue(AccountUtil.newAccount(context, sample("900002"), false));
            assertTrue(new Draft("upgrade-draft", "留存草稿").save());
            assertTrue(new TopForum("21").save());

            HistoryHelper history = new HistoryHelper(context);
            history.writeHistory("fixture", "测试吧", HistoryHelper.TYPE_BA);
            history.writeHistory("1001", ANCHOR, "带阅读位置", HistoryHelper.TYPE_THREAD);
            history.writeHistory("1002", "旧记录没有楼层", HistoryHelper.TYPE_THREAD);
        }

        assertFalse(app.getBoolean("first", true));
        assertTrue(app.getBoolean("notice_dialog", false));
        assertEquals("purple", ThemeUtil.getTheme(context));
        assertFalse(settings.getBoolean("collect_thread_see_lz", true));
        assertFalse(settings.getBoolean("auto_sign", true));
        assertEquals("08:17", settings.getString("auto_sign_time", null));
        assertEquals(2, AccountUtil.getAllAccounts().size());
        Account selected = AccountUtil.getLoginInfo(context);
        assertNotNull(selected);
        assertTrue("Wrong selected account", "900001".equals(selected.getUid()));
        for (String uid : new String[]{"900001", "900002"}) {
            Account item = AccountUtil.getAccountInfoByUid(uid);
            assertNotNull(item);
            assertTrue("Account display name changed", ("离线样例" + uid).equals(item.getNameShow()));
            assertTrue("Synthetic session changed", sample(uid).getBduss().equals(item.getBduss()));
            assertTrue("Synthetic cookie changed", sample(uid).getCookie().equals(item.getCookie()));
        }
        Draft draft = LitePal.where("hash = ?", "upgrade-draft").findFirst(Draft.class);
        assertNotNull(draft);
        assertEquals("留存草稿", draft.getContent());
        assertNotNull(LitePal.where("forumId = ?", "21").findFirst(TopForum.class));
        assertEquals(3, new HistoryHelper(context).getAll().size());
        assertHistory("fixture", HistoryHelper.TYPE_BA, "");
        assertHistory("1001", HistoryHelper.TYPE_THREAD, ANCHOR);
        assertHistory("1002", HistoryHelper.TYPE_THREAD, "");
    }

    private static Account sample(String uid) {
        return new Account().setUid(uid).setName("fixture" + uid).setNameShow("离线样例" + uid)
                .setBduss("invalid-test-" + uid).setCookie("fixture=" + uid);
    }

    private static void assertHistory(String data, int type, String extras) {
        History record = LitePal.where("data = ?", data).findFirst(History.class);
        assertNotNull(record);
        assertEquals(type, record.getType());
        assertEquals(extras, record.getExtras());
    }
}
