package com.huanchengfly.tieba.post.utils;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

public class LoginCookiesTest {
    @Test
    public void parsesExactNamesAndPreservesEqualsInValues() {
        String cookies = "NOT_BDUSS=wrong; BDUSS_BFESS=wrong; BDUSS = synthetic==; STOKEN=token==";
        assertEquals("synthetic==", LoginCookies.value(cookies, "BDUSS"));
        assertEquals("token==", LoginCookies.value(cookies, "STOKEN"));
        assertNull(LoginCookies.value("NOT_BDUSS=wrong; BDUSS_BFESS=wrong", "BDUSS"));
        assertNull(LoginCookies.value("STOKEN_BFESS=wrong", "STOKEN"));
    }

    @Test
    public void rejectsEmptyAndMissingCookies() {
        for (String cookies : new String[]{null, "", "BDUSS=; STOKEN=  ", "BDUSS; unrelated=x"}) {
            assertNull(LoginCookies.value(cookies, "BDUSS"));
            assertNull(LoginCookies.value(cookies, "STOKEN"));
        }
    }

    @Test
    public void acceptsTrustedHttpsLandingPagesBeyondOriginalPath() {
        for (String url : new String[]{LoginCookies.RETURN_URL, "https://tieba.baidu.com/",
                "https://tiebac.baidu.com/p/123", "https://wapp.baidu.com/f?kw=test",
                "https://TIEBA.BAIDU.COM:443/mo/q/m?tab=mine#done"}) {
            assertTrue(url, LoginCookies.isTiebaPage(url));
        }
    }

    @Test
    public void rejectsUntrustedOriginsWithoutReadingCookieStore() {
        for (String url : new String[]{null, "not a url", "http://tieba.baidu.com/",
                "https://tieba.baidu.com.evil.example/", "https://tieba.baidu.com@evil.example/",
                "https://user@tieba.baidu.com/", "https://tieba.baidu.com:8443/",
                "https://passport.baidu.com/", LoginCookies.LOGIN_URL, "file:///tieba.baidu.com"}) {
            assertFalse(String.valueOf(url), LoginCookies.isTiebaPage(url));
            assertNull(LoginCookies.find(url, null, false, ignored -> {
                throw new AssertionError("Untrusted page must not trigger account detection");
            }));
        }
    }

    @Test
    public void usesCurrentPageBeforeFallbackOrigins() {
        Map<String, String> cookies = new HashMap<>();
        String page = "https://tieba.baidu.com/p/123";
        cookies.put(page, "BDUSS=new-account; STOKEN=new-token");
        cookies.put(LoginCookies.RETURN_URL, "BDUSS=old-account; STOKEN=old-token");
        assertEquals(cookies.get(page), LoginCookies.find(page, null, true, cookies::get));
    }

    @Test
    public void findsCookiesAtTrustedFallbackRoot() {
        Map<String, String> cookies = new HashMap<>();
        cookies.put("https://tieba.baidu.com/", "BDUSS=synthetic; STOKEN=token");
        assertEquals(cookies.get("https://tieba.baidu.com/"),
                LoginCookies.find(LoginCookies.RETURN_URL, "synthetic", true, cookies::get));
    }

    @Test
    public void neverCombinesTokensFromDifferentOriginsOrAccounts() {
        Map<String, String> cookies = new HashMap<>();
        cookies.put(LoginCookies.RETURN_URL, "BDUSS=current-account");
        cookies.put("https://tieba.baidu.com/", "STOKEN=token-without-bduss");
        cookies.put("https://tiebac.baidu.com/", "BDUSS=another-account; STOKEN=another-token");
        assertNull(LoginCookies.find(LoginCookies.RETURN_URL, "current-account", true, cookies::get));
        assertEquals("BDUSS=current-account",
                LoginCookies.find(LoginCookies.RETURN_URL, "current-account", false, cookies::get));
    }

    @Test
    public void incompleteTokenDoesNotCountAsCompletedLogin() {
        assertNull(LoginCookies.find(LoginCookies.RETURN_URL, "synthetic", true,
                ignored -> "BDUSS=synthetic; STOKEN=; STOKEN_BFESS=not-the-token"));
    }
}
