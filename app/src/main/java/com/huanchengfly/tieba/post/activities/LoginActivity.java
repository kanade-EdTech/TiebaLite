package com.huanchengfly.tieba.post.activities;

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
import com.huanchengfly.tieba.post.api.Error;
import com.huanchengfly.tieba.post.api.interfaces.CommonCallback;
import com.huanchengfly.tieba.post.fragments.WebViewFragment;
import com.huanchengfly.tieba.post.interfaces.WebViewListener;
import com.huanchengfly.tieba.post.models.MyInfoBean;
import com.huanchengfly.tieba.post.models.database.Account;
import com.huanchengfly.tieba.post.utils.AccountUtil;
import com.huanchengfly.tieba.post.utils.LoginCookies;
import com.huanchengfly.tieba.post.utils.ThemeUtil;
import com.huanchengfly.tieba.post.utils.Util;

public class LoginActivity extends BaseActivity implements WebViewListener {
    private static final String WEB_FRAGMENT = "WebViewFragment";
    private Toolbar toolbar;
    private boolean loginInProgress;
    private boolean loginCompleted;
    private String attemptedBduss;
    private Snackbar progress;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);
        ThemeUtil.setTranslucentThemeBackground(findViewById(R.id.background));
        toolbar = (Toolbar) findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        ActionBar actionBar = getSupportActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(true);
            actionBar.setTitle(R.string.title_login);
        }
        if (savedInstanceState == null) {
            getSupportFragmentManager().beginTransaction()
                    .replace(R.id.main, WebViewFragment.newInstance(
                            LoginCookies.LOGIN_URL, "LoginActivity"), WEB_FRAGMENT)
                    .commit();
        }
    }

    @Override
    public void setTitle(String newTitle) {
        if (toolbar != null) toolbar.setTitle(newTitle);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Fragment fragment = getSupportFragmentManager().findFragmentByTag(WEB_FRAGMENT);
        if (fragment instanceof WebViewFragment) {
            WebView view = ((WebViewFragment) fragment).getWebView();
            if (view != null) completeLogin(view, view.getUrl());
        }
    }

    @Override
    public void onPageFinished(WebView view, String url) {
        completeLogin(view, url);
    }

    @Override
    public void onVisitedHistoryChanged(WebView view, String url) {
        completeLogin(view, url);
    }

    private void completeLogin(WebView view, String url) {
        if (loginInProgress || loginCompleted || isFinishing() || isDestroyed()) return;
        CookieManager cookieManager = CookieManager.getInstance();
        String cookies = LoginCookies.find(url, null, false, cookieManager::getCookie);
        String bduss = LoginCookies.value(cookies, "BDUSS");
        if (bduss == null || bduss.equals(attemptedBduss)) return;

        attemptedBduss = bduss;
        loginInProgress = true;
        if (progress != null) progress.dismiss();
        progress = Util.createSnackbar(view, R.string.login_checking, Snackbar.LENGTH_INDEFINITE);
        progress.show();
        AccountUtil.updateUserInfoByBduss(this, bduss, new CommonCallback<MyInfoBean>() {
            @Override
            public void onSuccess(MyInfoBean data) {
                if (isFinishing() || isDestroyed()) return;
                String currentCookies = LoginCookies.find(view.getUrl(), null, false, cookieManager::getCookie);
                if (!bduss.equals(LoginCookies.value(currentCookies, "BDUSS"))) {
                    // The web session changed while verification was in flight.
                    loginInProgress = false;
                    attemptedBduss = null;
                    progress.dismiss();
                    completeLogin(view, view.getUrl());
                    return;
                }
                // Select the verified web account, never the previously active account.
                Account account = AccountUtil.getAccountInfoByBduss(bduss);
                if (account == null) {
                    showRetry(view, false);
                    return;
                }
                String completeCookies = LoginCookies.find(view.getUrl(), bduss, true, cookieManager::getCookie);
                boolean credentialsSaved = completeCookies != null
                        && AccountUtil.updateLoginInfo(completeCookies);
                if (!AccountUtil.switchUser(LoginActivity.this, account.getId())) {
                    showRetry(view, false);
                    return;
                }
                loginCompleted = true;
                loginInProgress = false;
                progress.dismiss();
                if (credentialsSaved) {
                    Toast.makeText(LoginActivity.this, R.string.login_completed, Toast.LENGTH_SHORT).show();
                } else {
                    startActivity(UpdateInfoActivity.newIntent(LoginActivity.this,
                            UpdateInfoActivity.ACTION_UPDATE_LOGIN_INFO));
                }
                finish();
            }

            @Override
            public void onFailure(int code, String error) {
                if (!isFinishing() && !isDestroyed()) {
                    showRetry(view, code == Error.ERROR_LOGGED_IN_EXPIRED);
                }
            }
        });
    }

    private void showRetry(WebView view, boolean expired) {
        loginInProgress = false;
        progress.setText(R.string.login_check_failed)
                .setAction(R.string.login_retry, button -> {
                    attemptedBduss = null;
                    if (expired) view.loadUrl(LoginCookies.LOGIN_URL);
                    else completeLogin(view, view.getUrl());
                });
    }

    @Override
    protected void onDestroy() {
        if (progress != null) progress.dismiss();
        super.onDestroy();
    }

    @Override
    public void onPageStarted(WebView view, String url, Bitmap favicon) {
    }
}
