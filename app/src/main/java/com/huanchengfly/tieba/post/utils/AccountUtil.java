package com.huanchengfly.tieba.post.utils;

import android.content.Context;
import android.content.Intent;
import android.webkit.CookieManager;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.huanchengfly.tieba.post.R;
import com.huanchengfly.tieba.post.api.Error;
import com.huanchengfly.tieba.post.api.TiebaApi;
import com.huanchengfly.tieba.post.api.interfaces.CommonCallback;
import com.huanchengfly.tieba.post.api.retrofit.exception.TiebaException;
import com.huanchengfly.tieba.post.models.MyInfoBean;
import com.huanchengfly.tieba.post.models.database.Account;
import com.huanchengfly.tieba.post.sign.SignJobs;

import org.litepal.LitePal;

import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class AccountUtil {
    public static final String TAG = "AccountUtil";
    public static final String ACTION_SWITCH_ACCOUNT = "com.huanchengfly.tieba.post.action.SWITCH_ACCOUNT";

    @Nullable
    public static Account getLoginInfo(@NonNull Context context) {
        int loginUser = context.getSharedPreferences("accountData", Context.MODE_PRIVATE).getInt("now", -1);
        if (loginUser == -1) {
            return null;
        }
        return getAccountInfo(loginUser);
    }

    public static List<Account> getAllAccounts() {
        return LitePal.findAll(Account.class);
    }

    public static Account getAccountInfo(int accountId) {
        return LitePal.where("id = ?", String.valueOf(accountId)).findFirst(Account.class);
    }

    public static Account getAccountInfoByUid(@NonNull String uid) {
        return LitePal.where("uid = ?", uid).findFirst(Account.class);
    }

    public static Account getAccountInfoByBduss(@NonNull String bduss) {
        return LitePal.where("bduss = ?", bduss).findFirst(Account.class);
    }

    public static boolean isLoggedIn(@NonNull Context context) {
        return (getLoginInfo(context) != null);
    }

    public static boolean newAccount(@NonNull Context context, @NonNull Account account, boolean needSwitch) {
        if (account.save()) {
            if (needSwitch) {
                return switchUser(context, account.getId());
            }
            return true;
        }
        return false;
    }

    public static boolean switchUser(@NonNull Context context, int id) {
        Account previous = getLoginInfo(context);
        boolean saved = context.getSharedPreferences("accountData", Context.MODE_PRIVATE).edit().putInt("now", id).commit();
        if (saved && previous != null && previous.getId() != id) {
            SignJobs.cancel(context, previous.getUid(), false);
        }
        if (saved) context.sendBroadcast(new Intent().setAction(ACTION_SWITCH_ACCOUNT));
        return saved;
    }

    public static void updateUserInfo(@NonNull Context context, CommonCallback<MyInfoBean> commonCallback) {
        Account account = getLoginInfo(context);
        if (account == null) {
            commonCallback.onFailure(Error.ERROR_NOT_LOGGED_IN, "未登录");
            return;
        }
        updateUserInfoByBduss(context, account.getBduss(), commonCallback);
    }

    public static boolean updateLoginInfo(@NonNull String cookie) {
        String bduss = LoginCookies.value(cookie, "BDUSS");
        String sToken = LoginCookies.value(cookie, "STOKEN");
        if (bduss != null && sToken != null) {
            try {
                Account account = getAccountInfoByBduss(bduss);
                if (account != null) {
                    return account.setsToken(sToken)
                            .setCookie(cookie)
                            .update(account.getId()) > 0;
                }
            } catch (RuntimeException e) {
                // Keep the retry path available without logging credential-bearing SQL.
                return false;
            }
        }
        return false;
    }

    public static void updateUserInfoByBduss(@NonNull Context context, @NonNull String bduss, @Nullable CommonCallback<MyInfoBean> commonCallback) {
        TiebaApi.getInstance().myInfo(AccountUtil.getBdussCookie(bduss)).enqueue(new Callback<MyInfoBean>() {
            @Override
            public void onResponse(@NonNull Call<MyInfoBean> call, @NonNull Response<MyInfoBean> response) {
                saveUserInfo(bduss, response.body(), ACCOUNT_STORE, commonCallback);
            }

            @Override
            public void onFailure(@NonNull Call<MyInfoBean> call, @NonNull Throwable t) {
                if (commonCallback != null) {
                    if (t instanceof TiebaException) {
                        commonCallback.onFailure(((TiebaException) t).getCode(), t.getMessage());
                    } else {
                        commonCallback.onFailure(-1, t.getMessage());
                    }
                }
            }
        });
    }

    interface AccountStore {
        Account find(String bduss, String uid);
        boolean save(Account account, boolean isNew);
    }

    private static final AccountStore ACCOUNT_STORE = new AccountStore() {
        @Override
        public Account find(String bduss, String uid) {
            Account account = getAccountInfoByBduss(bduss);
            return account != null ? account : getAccountInfoByUid(uid);
        }

        @Override
        public boolean save(Account account, boolean isNew) {
            return isNew ? account.save() : account.update(account.getId()) > 0;
        }
    };

    // Shared completion path guarantees a callback for both new and existing accounts.
    static void saveUserInfo(String bduss, MyInfoBean info, AccountStore store,
                             @Nullable CommonCallback<MyInfoBean> callback) {
        if (info == null || info.getData() == null || info.getErrorCode() != 0) {
            if (callback != null) callback.onFailure(Error.ERROR_UNKNOWN, "无法获取用户信息，请重试");
            return;
        }
        if (!info.getData().isLogin() || info.getData().getUid() <= 0) {
            if (callback != null) callback.onFailure(Error.ERROR_LOGGED_IN_EXPIRED, "登录已过期");
            return;
        }
        boolean saved;
        try {
            String uid = String.valueOf(info.getData().getUid());
            Account account = store.find(bduss, uid);
            boolean isNew = account == null;
            if (isNew) account = new Account();
            // Credentials for a previous BDUSS must not survive renewal of this account.
            if (!bduss.equals(account.getBduss())) {
                account.setsToken(null).setCookie(null);
                if (!isNew) {
                    account.setToDefault("sToken");
                    account.setToDefault("cookie");
                }
            }
            account.setBduss(bduss)
                    .setPortrait(info.getData().getAvatarUrl())
                    .setUid(uid)
                    .setTbs(info.getData().getTbs())
                    .setItbTbs(info.getData().getItbTbs())
                    .setName(info.getData().getName())
                    .setNameShow(info.getData().getShowName());
            saved = store.save(account, isNew);
        } catch (RuntimeException e) {
            // Database exceptions may contain credentials; report a generic failure.
            saved = false;
        }
        if (callback != null) {
            if (saved) callback.onSuccess(info);
            else callback.onFailure(Error.ERROR_UNKNOWN, "无法保存登录信息，请重试");
        }
    }

    @SuppressWarnings("ApplySharedPref")
    public static void exit(@NonNull Context context) {
        List<Account> accounts = getAllAccounts();
        Account account = getLoginInfo(context);
        if (account == null) return;
        SignJobs.cancel(context, account.getUid(), true);
        account.delete();
        CookieManager.getInstance().removeAllCookies(null);
        if (accounts.size() > 1) {
            accounts = getAllAccounts();
            account = accounts.get(0);
            switchUser(context, account.getId());
            Toast.makeText(context, "退出登录成功，已切换至账号 " + account.getNameShow(), Toast.LENGTH_SHORT).show();
            return;
        }
        context.getSharedPreferences("accountData", Context.MODE_PRIVATE).edit().clear().commit();
        Toast.makeText(context, R.string.toast_exit_account_success, Toast.LENGTH_SHORT).show();
    }

    @Nullable
    public static String getSToken(Context context) {
        if (context == null) return null;
        Account account = AccountUtil.getLoginInfo(context);
        if (account != null) {
            return account.getsToken();
        }
        return null;
    }

    @Nullable
    public static String getCookie(Context context) {
        if (context == null) return null;
        Account account = AccountUtil.getLoginInfo(context);
        if (account != null) {
            return account.getCookie();
        }
        return null;
    }

    @Nullable
    public static String getUid(Context context) {
        if (context == null) return null;
        Account account = AccountUtil.getLoginInfo(context);
        if (account != null) {
            return account.getUid();
        }
        return null;
    }

    @Nullable
    public static String getBduss(Context context) {
        if (context == null) return null;
        Account account = AccountUtil.getLoginInfo(context);
        if (account != null) {
            return account.getBduss();
        }
        return null;
    }

    @Nullable
    public static String getBdussCookie(Context context) {
        if (context == null) return null;
        String bduss = getBduss(context);
        if (bduss != null) {
            return getBdussCookie(bduss);
        }
        return null;
    }

    @NonNull
    public static String getBdussCookie(@NonNull String bduss) {
        return "BDUSS=" + bduss + "; path=/; domain=.baidu.com; httponly";
    }
}
