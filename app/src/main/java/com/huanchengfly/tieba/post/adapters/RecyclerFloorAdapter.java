package com.huanchengfly.tieba.post.adapters;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.util.DisplayMetrics;
import com.huanchengfly.tieba.post.reading.PostPictures;
import com.huanchengfly.tieba.post.reading.ReadingContent;
import com.huanchengfly.tieba.post.reading.ReadingIds;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.bumptech.glide.request.RequestOptions;
import com.huanchengfly.tieba.post.R;
import com.huanchengfly.tieba.post.activities.BaseActivity;
import com.huanchengfly.tieba.post.activities.ReplyActivity;
import com.huanchengfly.tieba.post.api.TiebaApi;
import com.huanchengfly.tieba.post.api.models.CommonResponse;
import com.huanchengfly.tieba.post.api.models.SubFloorListBean;
import com.huanchengfly.tieba.post.api.models.ThreadContentBean;
import com.huanchengfly.tieba.post.components.LinkMovementClickMethod;
import com.huanchengfly.tieba.post.components.LinkTouchMovementMethod;
import com.huanchengfly.tieba.post.components.spans.MyURLSpan;
import com.huanchengfly.tieba.post.components.spans.MyUserSpan;
import com.huanchengfly.tieba.post.fragments.ConfirmDialogFragment;
import com.huanchengfly.tieba.post.fragments.MenuDialogFragment;
import com.huanchengfly.tieba.post.models.ReplyInfoBean;
import com.huanchengfly.tieba.post.utils.AccountUtil;
import com.huanchengfly.tieba.post.utils.BilibiliUtil;
import com.huanchengfly.tieba.post.utils.EmotionUtil;
import com.huanchengfly.tieba.post.utils.ImageUtil;
import com.huanchengfly.tieba.post.utils.NavigationHelper;
import com.huanchengfly.tieba.post.utils.StringUtil;
import com.huanchengfly.tieba.post.utils.ThemeUtil;
import com.huanchengfly.tieba.post.utils.Util;
import com.huanchengfly.tieba.post.widgets.MarkedImageView;
import com.huanchengfly.tieba.post.widgets.MyLinearLayout;
import com.huanchengfly.tieba.post.widgets.VoicePlayerView;
import com.huanchengfly.tieba.post.widgets.theme.TintMySpannableTextView;
import com.huanchengfly.tieba.post.widgets.theme.TintTextView;
import com.othershe.baseadapter.ViewHolder;
import com.othershe.baseadapter.base.CommonBaseAdapter;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class RecyclerFloorAdapter extends CommonBaseAdapter<SubFloorListBean.PostInfo> {
    public static final String TAG = "RecyclerFloorAdapter";
    private static final int TEXT_VIEW_TYPE_CONTENT = 0;
    private NavigationHelper navigationHelper;
    private RequestOptions avatarRequestOptions;
    private LinearLayout.LayoutParams defaultLayoutParams;
    private RequestOptions defaultRequestOptions;
    private Float maxWidth;
    private SubFloorListBean dataBean;
    private final ReadingIds ids = new ReadingIds();

    public RecyclerFloorAdapter(Context context) {
        super(context, null, true);
        setOnItemClickListener((viewHolder, postInfo, position) -> {
            if (!canReply()) return;
            int floor = ReadingContent.number(dataBean.getPost().getFloor());
            int pn = floor - (floor % 30);
            ThreadContentBean.UserInfoBean userInfoBean = postInfo.getAuthor();
            mContext.startActivity(new Intent(mContext, ReplyActivity.class)
                    .putExtra("data", new ReplyInfoBean(dataBean.getThread().getId(),
                            dataBean.getForum().getId(),
                            dataBean.getForum().getName(),
                            dataBean.getAnti().getTbs(),
                            dataBean.getPost().getId(),
                            postInfo.getId(),
                            dataBean.getPost().getFloor(),
                            userInfoBean != null ? userInfoBean.getNameShow() : "",
                            AccountUtil.getLoginInfo(mContext).getNameShow()).setPn(String.valueOf(pn)).toString()));
        });
        avatarRequestOptions = new RequestOptions()
                .placeholder(R.drawable.bg_placeholder_circle)
                .circleCrop()
                .skipMemoryCache(true);
        navigationHelper = NavigationHelper.newInstance(mContext);
        DisplayMetrics dm = mContext.getResources().getDisplayMetrics();
        maxWidth = (float) dm.widthPixels;
        defaultLayoutParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        defaultLayoutParams.setMargins(0, 8, 0, 8);
        defaultRequestOptions = new RequestOptions()
                .placeholder(R.drawable.bg_placeholder)
                .skipMemoryCache(true);
    }

    public void setData(SubFloorListBean data) {
        dataBean = data;
        ids.clear();
        setNewData(rows(data, true));
    }

    public void addData(SubFloorListBean data) {
        dataBean = data;
        setLoadMoreData(rows(data, false));
    }

    private List<SubFloorListBean.PostInfo> rows(SubFloorListBean data, boolean first) {
        List<SubFloorListBean.PostInfo> rows = new ArrayList<>();
        if (first && ids.add(data.getPost().getId())) rows.add(data.getPost());
        if (data.getSubPostList() != null) {
            for (SubFloorListBean.PostInfo item : data.getSubPostList()) {
                if (item != null && ids.add(item.getId())) rows.add(item);
            }
        }
        return rows;
    }

    private boolean canReply() {
        return dataBean.getAnti() != null && dataBean.getForum() != null &&
                AccountUtil.getLoginInfo(mContext) != null;
    }

    private void showMenu(SubFloorListBean.PostInfo postInfo, int position) {
        ThreadContentBean.UserInfoBean userInfoBean = postInfo.getAuthor();
        MenuDialogFragment.newInstance(R.menu.menu_thread_item, null)
                .setOnNavigationItemSelectedListener(item -> {
                    switch (item.getItemId()) {
                        case R.id.menu_reply:
                            if (!canReply()) return false;
                            int floor = ReadingContent.number(dataBean.getPost().getFloor());
                            int pn = floor - (floor % 30);
                            String replyData = new ReplyInfoBean(dataBean.getThread().getId(),
                                    dataBean.getForum().getId(),
                                    dataBean.getForum().getName(),
                                    dataBean.getAnti().getTbs(),
                                    dataBean.getPost().getId(),
                                    postInfo.getId(),
                                    dataBean.getPost().getFloor(),
                                    userInfoBean != null ? userInfoBean.getNameShow() : "",
                                    AccountUtil.getLoginInfo(mContext).getNameShow()).setPn(String.valueOf(pn)).toString();
                            mContext.startActivity(new Intent(mContext, ReplyActivity.class)
                                    .putExtra("data", replyData));
                            return true;
                        case R.id.menu_report:
                            if (dataBean.getForum() == null) return false;
                            navigationHelper.navigationByData(NavigationHelper.ACTION_URL, mContext.getString(R.string.url_post_report, dataBean.getForum().getId(), dataBean.getThread().getId(), postInfo.getId()));
                            return true;
                        case R.id.menu_copy:
                            if (postInfo.getContent() == null) return false;
                            StringBuilder stringBuilder = new StringBuilder();
                            for (ThreadContentBean.ContentBean contentBean : postInfo.getContent()) {
                                if (!ReadingContent.usable(contentBean)) continue;
                                switch (contentBean.getType()) {
                                    case "2":
                                        contentBean.setText("#(" + contentBean.getC() + ")");
                                        break;
                                    case "3":
                                    case "20":
                                        contentBean.setText("[图片]\n");
                                        break;
                                    case "10":
                                        contentBean.setText("[语音]\n");
                                        break;
                                }
                                if (contentBean.getText() != null) {
                                    stringBuilder.append(contentBean.getText());
                                }
                            }
                            Util.showCopyDialog((BaseActivity) mContext, stringBuilder.toString(), postInfo.getId());
                            return true;
                        case R.id.menu_delete:
                            if (canReply() && postInfo.getAuthor() != null && TextUtils.equals(AccountUtil.getLoginInfo(mContext).getUid(), postInfo.getAuthor().getId())) {
                                ConfirmDialogFragment.newInstance(mContext.getString(R.string.title_dialog_del_post))
                                        .setOnConfirmListener(() -> {
                                            TiebaApi.getInstance()
                                                    .delPost(dataBean.getForum().getId(), dataBean.getForum().getName(), dataBean.getThread().getId(), postInfo.getId(), dataBean.getAnti().getTbs(), true, true)
                                                    .enqueue(new Callback<CommonResponse>() {
                                                        @Override
                                                        public void onResponse(@NotNull Call<CommonResponse> call, @NotNull Response<CommonResponse> response) {
                                                            Toast.makeText(mContext, R.string.toast_success, Toast.LENGTH_SHORT).show();
                                                            remove(position);
                                                        }

                                                        @Override
                                                        public void onFailure(@NotNull Call<CommonResponse> call, @NotNull Throwable t) {
                                                            Toast.makeText(mContext, t.getMessage(), Toast.LENGTH_SHORT).show();
                                                        }
                                                    });
                                        })
                                        .show(((BaseActivity) mContext).getSupportFragmentManager(), postInfo.getId() + "_Confirm");
                            }
                            return true;
                    }
                    return false;
                })
                .setInitMenuCallback(menu -> {
                    if (canReply() && postInfo.getAuthor() != null && TextUtils.equals(AccountUtil.getLoginInfo(mContext).getUid(), postInfo.getAuthor().getId())) {
                        menu.findItem(R.id.menu_delete).setVisible(true);
                    }
                })
                .show(((BaseActivity) mContext).getSupportFragmentManager(), postInfo.getId() + "_Menu");
    }

    @Override
    protected void convert(ViewHolder holder, SubFloorListBean.PostInfo data, int position) {
        ThreadContentBean.UserInfoBean userInfoBean = data.getAuthor();
        if (dataBean != null && dataBean.getThread() != null && dataBean.getThread().getAuthor() != null && userInfoBean != null && userInfoBean.getId() != null && userInfoBean.getId().equals(dataBean.getThread().getAuthor().getId())) {
            holder.setVisibility(R.id.thread_list_item_user_lz_tip, View.VISIBLE);
        } else {
            holder.setVisibility(R.id.thread_list_item_user_lz_tip, View.GONE);
        }
        holder.getConvertView().setOnLongClickListener(v -> {
            showMenu(data, position);
            return true;
        });
        holder.setOnClickListener(R.id.thread_list_item_reply, view -> showMenu(data, position));
        holder.setText(R.id.thread_list_item_user_name, userInfoBean == null ? "" : StringUtil.getUsernameString(mContext, userInfoBean.getName(), userInfoBean.getNameShow()));
        holder.setText(R.id.thread_list_item_user_time, ReadingIds.valid(data.getTime()) ? DateUtils.getRelativeTimeSpanString(Long.parseLong(data.getTime()) * 1000L).toString() : "");
        if (userInfoBean != null) {
            String levelId = userInfoBean.getLevelId() == null || TextUtils.isEmpty(userInfoBean.getLevelId()) ? "?" : userInfoBean.getLevelId();
            ThemeUtil.setChipThemeByLevel(levelId,
                    holder.getView(R.id.thread_list_item_user_status),
                    holder.getView(R.id.thread_list_item_user_level),
                    holder.getView(R.id.thread_list_item_user_lz_tip));
            holder.setText(R.id.thread_list_item_user_level, levelId);
            holder.setOnClickListener(R.id.thread_list_item_user_avatar, view -> {
                NavigationHelper.toUserSpaceWithAnim(mContext, userInfoBean.getId(), StringUtil.getAvatarUrl(userInfoBean.getPortrait()), view);
            });
            ImageUtil.load(holder.getView(R.id.thread_list_item_user_avatar), ImageUtil.LOAD_TYPE_AVATAR, userInfoBean.getPortrait());
        } else {
            holder.setText(R.id.thread_list_item_user_level, "");
            holder.getView(R.id.thread_list_item_user_avatar).setOnClickListener(null);
            ImageUtil.load(holder.getView(R.id.thread_list_item_user_avatar), ImageUtil.LOAD_TYPE_AVATAR, "");
        }
        holder.setVisibility(R.id.thread_list_item_content_title, View.GONE);
        initContentView(holder, data);
    }

    @Override
    protected int getItemLayoutId() {
        return R.layout.item_thread_list;
    }

    private boolean appendTextToLastTextView(List<View> views, CharSequence newContent) {
        if (views.size() > 0) {
            View lastView = views.get(views.size() - 1);
            if (lastView instanceof TextView) {
                TextView lastTextView = (TextView) lastView;
                SpannableStringBuilder spannableStringBuilder = new SpannableStringBuilder(lastTextView.getText());
                spannableStringBuilder.append(newContent);
                setText(lastTextView, spannableStringBuilder);
                return false;
            }
        }
        return true;
    }

    private TextView createTextView(int type) {
        TextView textView;
        if (type == TEXT_VIEW_TYPE_CONTENT) {
            TintMySpannableTextView mySpannableTextView = new TintMySpannableTextView(mContext);
            mySpannableTextView.setTintResId(R.color.default_color_text);
            mySpannableTextView.setLinkTouchMovementMethod(LinkTouchMovementMethod.getInstance());
            textView = mySpannableTextView;
        } else {
            TintTextView tintTextView = new TintTextView(mContext);
            tintTextView.setTintResId(R.color.default_color_text);
            tintTextView.setMovementMethod(LinkMovementClickMethod.getInstance());
            textView = tintTextView;
        }
        textView.setFocusable(false);
        textView.setClickable(false);
        textView.setLongClickable(false);
        textView.setTextIsSelectable(false);
        textView.setOnClickListener(null);
        textView.setOnLongClickListener(null);
        textView.setLetterSpacing(0.02F);
        if (type == TEXT_VIEW_TYPE_CONTENT) {
            textView.setTextSize(16);
        }
        return textView;
    }

    private void setText(TextView textView, CharSequence content) {
        content = BilibiliUtil.replaceVideoNumberSpan(mContext, content);
        content = StringUtil.getEmotionContent(EmotionUtil.EMOTION_ALL_TYPE, textView, content);
        textView.setText(content);
    }

    private LinearLayout.LayoutParams getLayoutParams(ThreadContentBean.ContentBean contentBean) {
        if (!contentBean.getType().equals("3") && !contentBean.getType().equals("5")) {
            return defaultLayoutParams;
        }
        int width = Math.round(maxWidth);
        int height = ReadingContent.mediaHeight(contentBean, width);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(width, height);
        layoutParams.gravity = Gravity.CENTER_HORIZONTAL;
        layoutParams.setMargins(0, 8, 0, 8);
        return layoutParams;
    }

    private CharSequence getLinkContent(CharSequence newContent, String url) {
        return getLinkContent("", newContent, url);
    }

    private CharSequence getLinkContent(CharSequence oldContent, CharSequence newContent, String url) {
        if (TextUtils.isEmpty(url) || url.trim().isEmpty()) {
            return new SpannableStringBuilder(oldContent).append(newContent);
        }
        int start = oldContent.length();
        int end = start + newContent.length();
        SpannableStringBuilder spannableStringBuilder = new SpannableStringBuilder(oldContent);
        spannableStringBuilder.append(newContent);
        spannableStringBuilder.setSpan(new MyURLSpan(mContext, url), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return spannableStringBuilder;
    }

    private boolean appendLinkToLastTextView(List<View> views, CharSequence newContent, String url) {
        if (views.size() > 0) {
            View lastView = views.get(views.size() - 1);
            if (lastView instanceof TextView) {
                TextView lastTextView = (TextView) lastView;
                setText(lastTextView, getLinkContent(lastTextView.getText(), newContent, url));
                return false;
            }
        }
        return true;
    }

    private boolean canLoadGlide() {
        if (mContext instanceof Activity) {
            return !((Activity) mContext).isDestroyed();
        }
        return false;
    }

    private boolean appendUserToLastTextView(List<View> views, CharSequence newContent, String uid) {
        if (views.size() > 0) {
            View lastView = views.get(views.size() - 1);
            if (lastView instanceof TextView) {
                TextView lastTextView = (TextView) lastView;
                setText(lastTextView, getUserContent(lastTextView.getText(), newContent, uid));
                return false;
            }
        }
        return true;
    }

    private CharSequence getUserContent(CharSequence newContent, String uid) {
        return getUserContent("", newContent, uid);
    }

    private CharSequence getUserContent(CharSequence oldContent, CharSequence newContent, String uid) {
        if (!ReadingIds.valid(uid)) return new SpannableStringBuilder(oldContent).append(newContent);
        int start = oldContent.length();
        int end = start + newContent.length();
        SpannableStringBuilder spannableStringBuilder = new SpannableStringBuilder(oldContent);
        spannableStringBuilder.append(newContent);
        spannableStringBuilder.setSpan(new MyUserSpan(mContext, uid), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return spannableStringBuilder;
    }

    private List<View> getContentViews(SubFloorListBean.PostInfo postListItemBean) {
        List<View> views = new ArrayList<>();
        if (postListItemBean.getContent() == null) return views;
        PostPictures pictures = null;
        for (ThreadContentBean.ContentBean contentBean : postListItemBean.getContent()) {
            if (!ReadingContent.usable(contentBean)) continue;
            switch (contentBean.getType()) {
                case "0":
                case "9": {
                    if (appendTextToLastTextView(views, contentBean.getText())) {
                        TextView textView = createTextView(TEXT_VIEW_TYPE_CONTENT);
                        textView.setLayoutParams(getLayoutParams(contentBean));
                        setText(textView, contentBean.getText());
                        views.add(textView);
                    }
                }
                break;
                case "1":
                    if (appendLinkToLastTextView(views, contentBean.getText(), contentBean.getLink())) {
                        TextView textView = createTextView(TEXT_VIEW_TYPE_CONTENT);
                        textView.setLayoutParams(getLayoutParams(contentBean));
                        setText(textView, getLinkContent(contentBean.getText(), contentBean.getLink()));
                        views.add(textView);
                    }
                    break;
                case "2":
                    String emojiText = "#(" + contentBean.getC() + ")";
                    if (appendTextToLastTextView(views, emojiText)) {
                        TextView textView = createTextView(TEXT_VIEW_TYPE_CONTENT);
                        textView.setLayoutParams(getLayoutParams(contentBean));
                        setText(textView, emojiText);
                        views.add(textView);
                    }
                    break;
                case "3":
                    if (pictures == null) {
                        pictures = new PostPictures(mContext);
                        pictures.add(postListItemBean.getContent());
                    }
                    MarkedImageView imageView = new MarkedImageView(mContext);
                    imageView.setLayoutParams(getLayoutParams(contentBean));
                    imageView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                    if (pictures.bind(imageView, contentBean, null, false)) views.add(imageView);
                    break;
                case "4":
                    if (appendUserToLastTextView(views, contentBean.getText(), contentBean.getUid())) {
                        TextView textView = createTextView(TEXT_VIEW_TYPE_CONTENT);
                        textView.setLayoutParams(getLayoutParams(contentBean));
                        setText(textView, getUserContent(contentBean.getText(), contentBean.getUid()));
                        views.add(textView);
                    }
                    break;
                case "10":
                    String voiceUrl = "https://tiebac.baidu.com/c/p/voice?voice_md5=" + contentBean.getVoiceMD5() + "&play_from=pb_voice_play";
                    VoicePlayerView voicePlayerView = new VoicePlayerView(mContext);
                    voicePlayerView.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                    //voicePlayerView.setMini(false);
                    voicePlayerView.setDuration(ReadingContent.number(contentBean.getDuringTime()));
                    voicePlayerView.setUrl(voiceUrl);
                    views.add(voicePlayerView);
                    break;
            }
        }
        return views;
    }

    private void initContentView(ViewHolder viewHolder, SubFloorListBean.PostInfo postListItemBean) {
        MyLinearLayout myLinearLayout = viewHolder.getView(R.id.thread_list_item_content_content);
        myLinearLayout.removeAllViews();
        List<View> views = getContentViews(postListItemBean);
        if (views.isEmpty()) {
            TextView placeholder = createTextView(TEXT_VIEW_TYPE_CONTENT);
            placeholder.setLayoutParams(defaultLayoutParams);
            placeholder.setText(R.string.reading_unavailable_content);
            views.add(placeholder);
        }
        myLinearLayout.addViews(views);
    }
}
