package com.huanchengfly.tieba.post;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.huanchengfly.tieba.post.activities.NewIntroActivity;
import com.huanchengfly.tieba.post.utils.SharedPreferencesUtil;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/** Run on a dedicated test device, not a personal account installation. */
@RunWith(AndroidJUnit4.class)
public class IntroRestartTest {
    private SharedPreferences appData;
    private Object originalFirst;
    private Object originalStarted;

    @Before
    public void prepare() {
        Context context = ApplicationProvider.getApplicationContext();
        appData = SharedPreferencesUtil.get(context, SharedPreferencesUtil.SP_APP_DATA);
        originalFirst = appData.getAll().get("first");
        originalStarted = appData.getAll().get("intro_started");
        appData.edit().putBoolean("first", true).remove("intro_started").commit();
    }

    @After
    public void restore() {
        SharedPreferences.Editor editor = appData.edit();
        restoreBoolean(editor, "first", originalFirst);
        restoreBoolean(editor, "intro_started", originalStarted);
        editor.commit();
    }

    private void restoreBoolean(SharedPreferences.Editor editor, String key, Object original) {
        if (original == null) {
            editor.remove(key);
        } else {
            editor.putBoolean(key, (Boolean) original);
        }
    }

    @Test
    public void firstLaunchDoesNotAskToReset() {
        try (ActivityScenario<NewIntroActivity> scenario = ActivityScenario.launch(NewIntroActivity.class)) {
            onView(withText(R.string.title_intro_reset)).check(doesNotExist());
            onView(withText(R.string.title_welcome)).check(matches(isDisplayed()));
        }
    }

    @Test
    public void interruptedSetupAsksBeforeReplaying() {
        appData.edit().putBoolean("intro_started", true).commit();
        try (ActivityScenario<NewIntroActivity> scenario = ActivityScenario.launch(NewIntroActivity.class)) {
            onView(withText(R.string.title_intro_reset)).check(matches(isDisplayed()));
            onView(withText(R.string.button_intro_reset)).perform(click());
            onView(withText(R.string.title_intro_reset)).check(doesNotExist());
            onView(withText(R.string.title_welcome)).check(matches(isDisplayed()));
        }
    }

    @Test
    public void completedLegacySetupCanKeepExistingSettings() {
        appData.edit().putBoolean("first", false).commit();
        Context context = ApplicationProvider.getApplicationContext();
        SharedPreferences settings = SharedPreferencesUtil.get(context, SharedPreferencesUtil.SP_SETTINGS);
        java.util.Map<String, ?> before = settings.getAll();
        try (ActivityScenario<NewIntroActivity> scenario = ActivityScenario.launch(NewIntroActivity.class)) {
            onView(withText(R.string.title_intro_reset)).check(matches(isDisplayed()));
            onView(withText(R.string.button_intro_keep)).perform(click());
            assertFalse(appData.getBoolean("first", true));
            assertEquals(before, settings.getAll());
        }
    }
}
