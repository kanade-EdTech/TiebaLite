package com.huanchengfly.tieba.post.utils;

import com.huanchengfly.tieba.post.api.Error;
import com.huanchengfly.tieba.post.api.interfaces.CommonCallback;
import com.huanchengfly.tieba.post.models.MyInfoBean;
import com.huanchengfly.tieba.post.models.database.Account;

import org.junit.Test;

import static org.junit.Assert.*;

public class AccountUtilTest {
    @Test
    public void firstAccountPersistsBeforeExactlyOneSuccessCallback() {
        FakeStore store = new FakeStore();
        RecordingCallback callback = new RecordingCallback(store);
        MyInfoBean info = loggedInInfo();
        AccountUtil.saveUserInfo("synthetic-bduss", info, store, callback);
        assertEquals(1, callback.successes);
        assertEquals(0, callback.failures);
        assertSame(info, callback.info);
        assertTrue(store.isNew);
        assertEquals("123", store.saved.getUid());
        assertEquals("synthetic-bduss", store.saved.getBduss());
        assertEquals("test-user", store.saved.getName());
        assertEquals("Test User", store.saved.getNameShow());
        assertEquals("test-tbs", store.saved.getTbs());
        assertEquals("test-itb-tbs", store.saved.getItbTbs());
        assertEquals("test-portrait", store.saved.getPortrait());
    }

    @Test
    public void existingAccountAlsoCompletesAndKeepsMatchingCredentials() {
        FakeStore store = new FakeStore();
        store.existing = new Account().setBduss("same-bduss").setsToken("same-token")
                .setCookie("BDUSS=same-bduss; STOKEN=same-token");
        RecordingCallback callback = new RecordingCallback(store);
        AccountUtil.saveUserInfo("same-bduss", loggedInInfo(), store, callback);
        assertEquals(1, callback.successes);
        assertEquals(0, callback.failures);
        assertFalse(store.isNew);
        assertSame(store.existing, store.saved);
        assertEquals("same-token", store.saved.getsToken());
        assertEquals("BDUSS=same-bduss; STOKEN=same-token", store.saved.getCookie());
    }

    @Test
    public void renewedBdussInvalidatesOldTokenAndCookie() {
        FakeStore store = new FakeStore();
        store.existing = new Account().setBduss("old-bduss").setsToken("old-token").setCookie("old-cookie");
        RecordingCallback callback = new RecordingCallback(store);
        AccountUtil.saveUserInfo("new-bduss", loggedInInfo(), store, callback);
        assertEquals(1, callback.successes);
        assertEquals(0, callback.failures);
        assertEquals("new-bduss", store.saved.getBduss());
        assertNull(store.saved.getsToken());
        assertNull(store.saved.getCookie());
    }

    @Test
    public void failedSaveCallsFailureInsteadOfSuccess() {
        FakeStore store = new FakeStore();
        store.saveSucceeds = false;
        RecordingCallback callback = new RecordingCallback(store);
        AccountUtil.saveUserInfo("synthetic", loggedInInfo(), store, callback);
        assertEquals(0, callback.successes);
        assertEquals(1, callback.failures);
    }

    @Test
    public void persistenceExceptionReportsGenericErrorWithoutCredentials() {
        FakeStore store = new FakeStore();
        store.throwOnSave = true;
        RecordingCallback callback = new RecordingCallback(store);
        AccountUtil.saveUserInfo("synthetic", loggedInInfo(), store, callback);
        assertEquals(0, callback.successes);
        assertEquals(1, callback.failures);
        assertFalse(callback.error.contains("SENSITIVE_TEST_MARKER"));
    }

    @Test
    public void rejectsMissingOrFailedResponseBeforeTouchingAccountStore() {
        MyInfoBean failed = loggedInInfo();
        failed.setErrorCode(1);
        for (MyInfoBean info : new MyInfoBean[]{null, new MyInfoBean(), failed}) {
            FakeStore store = new FakeStore();
            RecordingCallback callback = new RecordingCallback(store);
            AccountUtil.saveUserInfo("synthetic", info, store, callback);
            assertEquals(0, store.finds);
            assertEquals(0, store.saves);
            assertEquals(0, callback.successes);
            assertEquals(1, callback.failures);
        }
    }

    @Test
    public void rejectsExpiredLoginOrInvalidUid() {
        MyInfoBean expired = loggedInInfo();
        expired.getData().isLogin = false;
        MyInfoBean invalidUid = loggedInInfo();
        invalidUid.getData().uid = 0;
        for (MyInfoBean info : new MyInfoBean[]{expired, invalidUid}) {
            FakeStore store = new FakeStore();
            RecordingCallback callback = new RecordingCallback(store);
            AccountUtil.saveUserInfo("synthetic", info, store, callback);
            assertEquals(0, store.finds);
            assertEquals(0, callback.successes);
            assertEquals(1, callback.failures);
            assertEquals(Error.ERROR_LOGGED_IN_EXPIRED, callback.code);
        }
    }

    @Test
    public void optionalCallbackDoesNotPreventPersistence() {
        FakeStore store = new FakeStore();
        AccountUtil.saveUserInfo("synthetic", loggedInInfo(), store, null);
        assertEquals(1, store.saves);
        AccountUtil.saveUserInfo("synthetic", null, store, null);
        assertEquals(1, store.saves);
    }

    private static MyInfoBean loggedInInfo() {
        MyInfoBean info = new MyInfoBean();
        MyInfoBean.MyInfoDataBean user = info.new MyInfoDataBean();
        user.uid = 123;
        user.isLogin = true;
        user.name = "test-user";
        user.showName = "Test User";
        user.tbs = "test-tbs";
        user.itbTbs = "test-itb-tbs";
        user.avatarUrl = "test-portrait";
        info.setData(user);
        return info;
    }

    private static class FakeStore implements AccountUtil.AccountStore {
        Account existing;
        Account saved;
        boolean isNew;
        boolean saveSucceeds = true;
        boolean throwOnSave;
        int finds;
        int saves;

        @Override
        public Account find(String bduss, String uid) {
            finds++;
            assertEquals("123", uid);
            return existing;
        }

        @Override
        public boolean save(Account account, boolean isNew) {
            saves++;
            if (throwOnSave) throw new IllegalStateException("SENSITIVE_TEST_MARKER");
            saved = account;
            this.isNew = isNew;
            return saveSucceeds;
        }
    }

    private static class RecordingCallback implements CommonCallback<MyInfoBean> {
        final FakeStore store;
        int successes;
        int failures;
        int code;
        String error;
        MyInfoBean info;

        RecordingCallback(FakeStore store) {
            this.store = store;
        }

        @Override
        public void onSuccess(MyInfoBean info) {
            assertEquals("Success must follow persistence", 1, store.saves);
            successes++;
            this.info = info;
        }

        @Override
        public void onFailure(int code, String error) {
            failures++;
            this.code = code;
            this.error = error;
        }
    }
}
