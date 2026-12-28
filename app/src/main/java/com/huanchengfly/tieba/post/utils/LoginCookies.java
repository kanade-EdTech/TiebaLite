package com.huanchengfly.tieba.post.utils;

import java.net.URI;
import java.net.URISyntaxException;

/** Reads one trusted origin's cookie header at a time; never combines accounts or hosts. */
public final class LoginCookies {
    public static final String RETURN_URL = "https://tieba.baidu.com/index/tbwise/mine";
    public static final String LOGIN_URL = "https://wappass.baidu.com/passport?login&u=https%3A%2F%2Ftieba.baidu.com%2Findex%2Ftbwise%2Fmine";

    private LoginCookies() {
    }

    public interface Reader {
        String get(String url);
    }

    public static boolean isTiebaPage(String url) {
        if (url == null) return false;
        try {
            URI uri = new URI(url);
            String host = uri.getHost();
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getRawUserInfo() == null
                    && (uri.getPort() == -1 || uri.getPort() == 443)
                    && ("tieba.baidu.com".equalsIgnoreCase(host)
                    || "tiebac.baidu.com".equalsIgnoreCase(host)
                    || "wapp.baidu.com".equalsIgnoreCase(host));
        } catch (URISyntaxException e) {
            return false;
        }
    }

    public static String value(String cookies, String name) {
        if (cookies == null) return null;
        for (String part : cookies.split(";")) {
            int separator = part.indexOf('=');
            if (separator > 0 && name.equals(part.substring(0, separator).trim())) {
                String value = part.substring(separator + 1).trim();
                if (!value.isEmpty()) return value;
            }
        }
        return null;
    }

    public static String find(String pageUrl, String expectedBduss, boolean requireSToken,
                              Reader reader) {
        if (!isTiebaPage(pageUrl)) return null;
        for (String url : new String[]{pageUrl, RETURN_URL, "https://tieba.baidu.com/",
                "https://tiebac.baidu.com/"}) {
            String cookies = reader.get(url);
            String bduss = value(cookies, "BDUSS");
            if (bduss != null && (expectedBduss == null || expectedBduss.equals(bduss))
                    && (!requireSToken || value(cookies, "STOKEN") != null)) {
                return cookies;
            }
        }
        return null;
    }
}
