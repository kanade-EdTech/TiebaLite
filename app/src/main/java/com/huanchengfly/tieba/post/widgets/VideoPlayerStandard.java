package com.huanchengfly.tieba.post.widgets;

import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.util.AttributeSet;
import android.view.View;
import android.webkit.URLUtil;
import android.widget.ImageButton;
import android.widget.Toast;

import androidx.cardview.widget.CardView;

import com.huanchengfly.tieba.post.R;
import com.huanchengfly.tieba.post.utils.DialogUtil;
import com.huanchengfly.tieba.post.utils.FileUtil;
import com.huanchengfly.tieba.post.utils.ImageUtil;

import cn.jzvd.JZDataSource;
import cn.jzvd.JZMediaSystem;
import cn.jzvd.JzvdStd;

public class VideoPlayerStandard extends JzvdStd {
    private static final long NETWORK_TIMEOUT_MS = 12_000L;
    private final Runnable networkTimeout = () -> {
        if (CURRENT_JZVD == this && mediaInterface instanceof NetworkVideoMedia &&
                (state == STATE_PREPARING || state == STATE_PREPARED || state == STATE_PREPARING_PLAYING)) {
            onError(MediaPlayer.MEDIA_ERROR_UNKNOWN, MediaPlayer.MEDIA_ERROR_TIMED_OUT);
        }
    };
    private ImageButton downloadBtn;
    private CardView background;

    public VideoPlayerStandard(Context context) {
        super(context);
    }

    public VideoPlayerStandard(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    public void setUp(JZDataSource source, int screen, Class mediaClass) {
        if (mediaClass == JZMediaSystem.class && URLUtil.isNetworkUrl(String.valueOf(source.getCurrentUrl()))) {
            mediaClass = NetworkVideoMedia.class;
        }
        super.setUp(source, screen, mediaClass);
    }

    private void startNetworkTimeout() {
        removeCallbacks(networkTimeout);
        if (mediaInterface instanceof NetworkVideoMedia) postDelayed(networkTimeout, NETWORK_TIMEOUT_MS);
    }

    @Override
    public void onStatePreparing() {
        super.onStatePreparing();
        startNetworkTimeout();
    }

    @Override
    public void onInfo(int what, int extra) {
        // Jzvd 7.2.3 stores the previous state globally. Repeated START events lose it.
        if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) {
            if (state == STATE_PLAYING) {
                onStatePreparingPlaying();
                startNetworkTimeout();
            }
        } else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END) {
            if (state == STATE_PREPARING_PLAYING) onStatePlaying();
        } else {
            super.onInfo(what, extra);
        }
    }

    @Override
    public void onStatePlaying() {
        removeCallbacks(networkTimeout);
        super.onStatePlaying();
    }

    @Override
    public void onStateError() {
        removeCallbacks(networkTimeout);
        super.onStateError();
    }

    @Override
    public void onStateNormal() {
        removeCallbacks(networkTimeout);
        super.onStateNormal();
    }

    @Override
    protected void onDetachedFromWindow() {
        // Fullscreen transitions detach and reattach this same view within one UI turn.
        if (CURRENT_JZVD == this) {
            post(() -> {
                if (CURRENT_JZVD == this && !isAttachedToWindow()) {
                    releaseAllVideos();
                }
            });
        }
        super.onDetachedFromWindow();
    }

    @Override
    public void init(Context context) {
        super.init(context);
        background = findViewById(R.id.background);
        background.setCardBackgroundColor(Color.TRANSPARENT);
        background.setRadius(ImageUtil.getRadiusPx(getContext()));
        downloadBtn = findViewById(R.id.download_btn);
        downloadBtn.setOnClickListener(this);
    }

    @Override
    public void setScreenTiny() {
        super.setScreenTiny();
        background.setCardBackgroundColor(Color.TRANSPARENT);
        background.setRadius(ImageUtil.getRadiusPx(getContext()));
        batteryTimeLayout.setVisibility(GONE);
        downloadBtn.setVisibility(INVISIBLE);
    }

    @Override
    public int getLayoutId() {
        return R.layout.layout_video_player;
    }

    @Override
    public void setScreenNormal() {
        super.setScreenNormal();
        background.setCardBackgroundColor(Color.TRANSPARENT);
        background.setRadius(ImageUtil.getRadiusPx(getContext()));
        fullscreenButton.setImageResource(R.drawable.ic_round_fullscreen);
        batteryTimeLayout.setVisibility(GONE);
        downloadBtn.setVisibility(INVISIBLE);
    }

    @Override
    public void setScreenFullscreen() {
        super.setScreenFullscreen();
        background.setCardBackgroundColor(Color.BLACK);
        background.setRadius(0);
        fullscreenButton.setImageResource(R.drawable.ic_round_fullscreen_exit);
        batteryTimeLayout.setVisibility(GONE);
        downloadBtn.setVisibility(VISIBLE);
    }

    @Override
    public void gotoScreenNormal() {
        try {
            super.gotoScreenNormal();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public void gotoScreenFullscreen() {
        try {
            super.gotoScreenFullscreen();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public void updateStartImage() {
        if (state == STATE_PLAYING) {
            startButton.setVisibility(VISIBLE);
            startButton.setImageResource(R.drawable.ic_round_pause);
            replayTextView.setVisibility(GONE);
        } else if (state == STATE_ERROR) {
            startButton.setVisibility(INVISIBLE);
            replayTextView.setVisibility(GONE);
        } else if (state == STATE_AUTO_COMPLETE) {
            startButton.setVisibility(VISIBLE);
            startButton.setImageResource(R.drawable.ic_round_replay);
            replayTextView.setVisibility(VISIBLE);
        } else {
            startButton.setImageResource(R.drawable.ic_round_play_arrow);
            replayTextView.setVisibility(GONE);
        }
    }

    @Override
    public void showWifiDialog() {
        DialogUtil.build(getContext())
                .setMessage(getResources().getString(R.string.tips_not_wifi))
                .setPositiveButton(getResources().getString(R.string.tips_not_wifi_confirm), (dialog, which) -> {
                    dialog.dismiss();
                    startVideo();
                    WIFI_TIP_DIALOG_SHOWED = true;
                })
                .setNegativeButton(getResources().getString(R.string.tips_not_wifi_cancel), (dialog, which) -> {
                    dialog.dismiss();
                    try {
                        clearFloatScreen();
                    } catch (NullPointerException e) {
                        e.printStackTrace();
                    }
                })
                .setOnCancelListener(DialogInterface::dismiss).create().show();
    }

    @Override
    public void onClick(View v) {
        switch (v.getId()) {
            case R.id.download_btn:
                String url = (String) jzDataSource.getCurrentUrl();
                FileUtil.downloadBySystem(getContext(), FileUtil.FILE_TYPE_VIDEO, url);
                Toast.makeText(getContext(), R.string.toast_start_download, Toast.LENGTH_SHORT).show();
                break;
            default:
                super.onClick(v);
                break;
        }
    }
}
