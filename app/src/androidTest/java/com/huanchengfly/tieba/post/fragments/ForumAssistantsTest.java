package com.huanchengfly.tieba.post.fragments;

import android.content.Context;
import android.text.Spanned;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.test.annotation.UiThreadTest;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.huanchengfly.tieba.post.R;
import com.huanchengfly.tieba.post.api.models.ForumTeam;
import com.huanchengfly.tieba.post.components.spans.MyUserSpan;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class ForumAssistantsTest {
    private View inflateInfo() {
        Context context = new ContextThemeWrapper(ApplicationProvider.getApplicationContext(), R.style.AppTheme);
        return LayoutInflater.from(context).inflate(R.layout.fragment_forum_info, null);
    }

    @Test
    @UiThreadTest
    public void longListExpandsAndKeepsDistinctProfileTargets() {
        View view = inflateInfo();
        ForumAssistants section = new ForumAssistants(view, () -> {});
        List<ForumTeam.Assistant> people = new ArrayList<>();
        for (int i = 1; i <= 6; i++) people.add(new ForumTeam.Assistant(String.valueOf(i), "同名"));
        section.render(new ForumTeam.Roster(ForumTeam.Status.COMPLETE, people));
        TextView names = view.findViewById(R.id.assistants);
        View toggle = view.findViewById(R.id.assistants_toggle);
        assertEquals(5, names.getText().toString().split("\\n").length);
        assertTrue(toggle.performClick());
        Spanned text = (Spanned) names.getText();
        MyUserSpan[] targets = text.getSpans(0, text.length(), MyUserSpan.class);
        assertEquals(6, targets.length);
        assertEquals("6", text.getSpans(text.length() - 1, text.length(), MyUserSpan.class)[0].uid);
        toggle.performClick();
        assertEquals(5, names.getText().toString().split("\\n").length);
    }

    @Test
    @UiThreadTest
    public void emptyRestrictedAndUnavailableAreDistinct() {
        View view = inflateInfo();
        int[] retries = {0};
        ForumAssistants section = new ForumAssistants(view, () -> retries[0]++);
        TextView status = view.findViewById(R.id.assistants_status);
        View retry = view.findViewById(R.id.assistants_retry);
        section.unavailable();
        assertEquals(View.VISIBLE, retry.getVisibility());
        retry.performClick();
        assertEquals(1, retries[0]);
        section.render(new ForumTeam.Roster(ForumTeam.Status.RESTRICTED, new ArrayList<>()));
        assertEquals(view.getResources().getString(R.string.forum_assistants_restricted), status.getText().toString());
        assertEquals(View.GONE, retry.getVisibility());
        section.render(new ForumTeam.Roster(ForumTeam.Status.COMPLETE, new ArrayList<>()));
        assertEquals(view.getResources().getString(R.string.forum_assistants_empty), status.getText().toString());
        assertEquals(View.GONE, view.findViewById(R.id.assistants).getVisibility());
    }
}
