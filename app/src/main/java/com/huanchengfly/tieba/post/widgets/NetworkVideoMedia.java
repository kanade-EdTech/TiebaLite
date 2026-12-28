package com.huanchengfly.tieba.post.widgets;

import android.media.MediaPlayer;

import androidx.annotation.Keep;

import cn.jzvd.JZMediaSystem;
import cn.jzvd.Jzvd;

/** Jzvd creates this class by reflection and reuses it across retries. */
@Keep
public final class NetworkVideoMedia extends JZMediaSystem {
    public NetworkVideoMedia(Jzvd player) {
        super(player);
    }

    // A pending callback from a released MediaPlayer may reach the UI after retry.
    private void deliver(MediaPlayer source, Runnable callback) {
        handler.post(() -> {
            if (source == mediaPlayer && jzvd.mediaInterface == this && Jzvd.CURRENT_JZVD == jzvd) {
                callback.run();
            }
        });
    }

    @Override
    public void onPrepared(MediaPlayer source) {
        deliver(source, jzvd::onPrepared);
    }

    @Override
    public void onCompletion(MediaPlayer source) {
        deliver(source, jzvd::onAutoCompletion);
    }

    @Override
    public boolean onError(MediaPlayer source, int what, int extra) {
        deliver(source, () -> jzvd.onError(what, extra));
        return true;
    }

    @Override
    public boolean onInfo(MediaPlayer source, int what, int extra) {
        deliver(source, () -> jzvd.onInfo(what, extra));
        return false;
    }

    @Override
    public void onBufferingUpdate(MediaPlayer source, int percent) {
        deliver(source, () -> jzvd.setBufferProgress(percent));
    }

    @Override
    public void onSeekComplete(MediaPlayer source) {
        deliver(source, jzvd::onSeekComplete);
    }

    @Override
    public void onVideoSizeChanged(MediaPlayer source, int width, int height) {
        deliver(source, () -> jzvd.onVideoSizeChanged(width, height));
    }
}
