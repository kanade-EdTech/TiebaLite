package com.huanchengfly.tieba.post.activities;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.webkit.CookieManager;
import android.webkit.WebView;
import android.widget.Toast;

import androidx.appcompat.app.ActionBar;
import androidx.appcompat.widget.Toolbar;
import androidx.fragment.app.Fragment;

import com.google.android.material.snackbar.Snackbar;
import com.huanchengfly.tieba.post.R;
import com.huanchengfly.tieba.post.fragments.WebViewFragment;
import com.huanchengfly.tieba.post.interfaces.WebViewListener;
import com.huanchengfly.tieba.post.utils.AccountUtil;
import com.huanchengfly.tieba.post.utils.LoginCookies;
import com.huanchengfly.tieba.post.utils.ThemeUtil;
import com.huanchengfly.tieba.post.utils.Util;

public class UpdateInfoActivity extends BaseActivity implements WebViewListener {
    public static final int ACTION_UPDATE_LOGIN_INFO = 0;
    private static final String EXTRA_ACTION = "action";
    private static final String WEB_FRAGMENT = "WebViewFragment";
    private boolean completed;
    private Snackbar pending;

    public static Intent newIntent(Context context, int action) {
        return new Intent(context, UpdateInfoActivity.class).putExtra(EXTRA_ACTION, action);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getIntent().getIntExtra(EXTRA_ACTION, ACTION_UPDATE_LOGIN_INFO) != ACTION_UPDATE_LOGIN_INFO) {
            finish();
            return;
        }
        setContentView(R.layout.activity_login);
        ThemeUtil.setTranslucentThemeBackground(findViewById(R.id.background));
        Toolbar toolbar = (Toolbar) findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        ActionBar actionBar = getSupportActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(true);
            actionBar.setTitle(R.string.title_update_stoken);
        }
        if (savedInstanceState == null) {
            getSupportFragmentManager().beginTransaction()
                    .replace(R.id.main, WebViewFragment.newInstance(
                            LoginCookies.RETURN_URL, "UpdateInfoActivity", false), WEB_FRAGMENT)
                    .commit();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        Fragment fragment = getSupportFragmentManager().findFragmentByTag(WEB_FRAGMENT);
        if (fragment instanceof WebViewFragment) {
            WebView view = ((WebViewFragment) fragment).getWebView();
            if (view != null) updateLoginInfo(view, view.getUrl(), false);
        }
    }

    @Override
    public void onPageFinished(WebView view, String url) {
        updateLoginInfo(view, url, true);
    }

    @Override
    public void onVisitedHistoryChanged(WebView view, String url) {
        updateLoginInfo(view, url, false);
    }

    private void updateLoginInfo(WebView view, String url, boolean pageFinished) {
        if (completed || isFinishing() || isDestroyed() || !LoginCookies.isTiebaPage(url)) return;
        String expectedBduss = AccountUtil.getBduss(this);
        if (expectedBduss == null) {
            restartLogin();
            return;
        }
        String cookies = LoginCookies.find(url, expectedBduss, true,
                CookieManager.getInstance()::getCookie);
        if (cookies != null && AccountUtil.updateLoginInfo(cookies)) {
            completed = true;
            if (pending != null) pending.dismiss();
            Toast.makeText(this, R.string.login_completed, Toast.LENGTH_SHORT).show();
            finish();
        } else if (pageFinished && pending == null) {
            // Intermediate passport pages are not evidence that authentication failed.
            pending = Util.createSnackbar(view, R.string.login_credentials_pending, Snackbar.LENGTH_INDEFINITE)
                    .setAction(R.string.login_retry, button -> {
                        pending = null;
                        String currentCookies = LoginCookies.find(view.getUrl(), null, false,
                                CookieManager.getInstance()::getCookie);
                        if (expectedBduss.equals(LoginCookies.value(currentCookies, "BDUSS"))) {
                            view.loadUrl(LoginCookies.RETURN_URL);
                        } else {
                            // A new web session must be verified before replacing local credentials.
                            restartLogin();
                        }
                    });
            pending.show();
        }
    }

    private void restartLogin() {
        startActivity(new Intent(this, LoginActivity.class));
        finish();
    }

    @Override
    protected void onDestroy() {
        if (pending != null) pending.dismiss();
        super.onDestroy();
    }

    @Override
    public void onPageStarted(WebView view, String url, Bitmap favicon) {
    }
}
