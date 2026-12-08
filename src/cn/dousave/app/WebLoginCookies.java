package cn.dousave.app;

import android.webkit.CookieManager;

final class WebLoginCookies {
    private WebLoginCookies() {}

    static void clear(String domain, String... urls) {
        CookieManager manager = CookieManager.getInstance();
        for (String url : urls) {
            String cookie = manager.getCookie(url);
            if (cookie == null) {
                continue;
            }
            for (String item : cookie.split(";")) {
                int separator = item.indexOf('=');
                if (separator > 0) {
                    String expired = item.substring(0, separator).trim() + "=; Max-Age=0; Path=/; Secure";
                    manager.setCookie(url, expired);
                    manager.setCookie(url, expired + "; Domain=" + domain);
                }
            }
        }
        manager.flush();
    }
}
