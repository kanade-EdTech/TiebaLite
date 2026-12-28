package com.huanchengfly.tieba.post.fragments;

import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.method.LinkMovementMethod;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.huanchengfly.tieba.post.R;
import com.huanchengfly.tieba.post.api.TiebaApi;
import com.huanchengfly.tieba.post.api.models.ForumTeam;
import com.huanchengfly.tieba.post.components.spans.MyUserSpan;

import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/** One roster per information-page view. Its request is independent of the web profile. */
final class ForumAssistants {
    private static final int PREVIEW_SIZE = 5;
    private final TextView title;
    private final TextView names;
    private final TextView toggle;
    private final TextView status;
    private final View retry;
    private Call<ForumTeam> pending;
    private String forumId;
    private boolean expanded;

    ForumAssistants(View view, Runnable retryInfo) {
        title = view.findViewById(R.id.assistants_title);
        names = view.findViewById(R.id.assistants);
        names.setMovementMethod(LinkMovementMethod.getInstance());
        toggle = view.findViewById(R.id.assistants_toggle);
        status = view.findViewById(R.id.assistants_status);
        retry = view.findViewById(R.id.assistants_retry);
        retry.setOnClickListener(v -> {
            if (forumId == null) retryInfo.run();
            else load(forumId);
        });
    }

    void cancel() {
        if (pending != null) pending.cancel();
        pending = null;
    }

    void load(String id) {
        cancel();
        if (!id.equals(forumId)) {
            expanded = false;
            clearNames();
        }
        forumId = id;
        showStatus(R.string.forum_assistants_loading, false);
        pending = TiebaApi.getInstance().forumTeam(id);
        pending.enqueue(new Callback<ForumTeam>() {
            @Override
            public void onResponse(@NonNull Call<ForumTeam> call, @NonNull Response<ForumTeam> response) {
                if (call != pending) return;
                pending = null;
                if (response.code() == 401 || response.code() == 403) {
                    restricted();
                } else if (!response.isSuccessful() || response.body() == null) {
                    unavailable();
                } else {
                    render(response.body().assistantsFor(id));
                }
            }

            @Override
            public void onFailure(@NonNull Call<ForumTeam> call, @NonNull Throwable error) {
                if (call != pending) return;
                pending = null;
                unavailable();
            }
        });
    }

    void unavailable() {
        showStatus(R.string.forum_assistants_error, true);
    }

    private void restricted() {
        clearNames();
        showStatus(R.string.forum_assistants_restricted, false);
    }

    private void clearNames() {
        title.setText(R.string.forum_assistants);
        names.setText(null);
        names.setVisibility(View.GONE);
        toggle.setVisibility(View.GONE);
        toggle.setOnClickListener(null);
    }

    private void showStatus(int message, boolean canRetry) {
        status.setText(message);
        status.setVisibility(View.VISIBLE);
        retry.setVisibility(canRetry ? View.VISIBLE : View.GONE);
    }

    void render(ForumTeam.Roster roster) {
        switch (roster.getStatus()) {
            case RESTRICTED:
                restricted();
                return;
            case UNAVAILABLE:
                unavailable();
                return;
            case PARTIAL:
                title.setText(R.string.forum_assistants);
                showStatus(R.string.forum_assistants_partial, true);
                break;
            case COMPLETE:
                if (roster.getAssistants().isEmpty()) {
                    clearNames();
                    showStatus(R.string.forum_assistants_empty, false);
                    return;
                }
                title.setText(title.getResources().getString(R.string.forum_assistants_count,
                        roster.getAssistants().size()));
                status.setVisibility(View.GONE);
                retry.setVisibility(View.GONE);
                break;
        }
        showNames(roster.getAssistants());
    }

    private void showNames(List<ForumTeam.Assistant> people) {
        SpannableStringBuilder text = new SpannableStringBuilder();
        int count = expanded ? people.size() : Math.min(people.size(), PREVIEW_SIZE);
        for (int i = 0; i < count; i++) {
            ForumTeam.Assistant person = people.get(i);
            if (i > 0) text.append('\n');
            text.append(person.getName(), new MyUserSpan(names.getContext(), person.getUid()),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        names.setText(text);
        names.setVisibility(View.VISIBLE);
        toggle.setVisibility(people.size() > PREVIEW_SIZE ? View.VISIBLE : View.GONE);
        toggle.setText(expanded ? toggle.getResources().getString(R.string.forum_assistants_less)
                : toggle.getResources().getString(R.string.forum_assistants_more, people.size()));
        toggle.setOnClickListener(v -> {
            expanded = !expanded;
            showNames(people);
        });
    }
}
