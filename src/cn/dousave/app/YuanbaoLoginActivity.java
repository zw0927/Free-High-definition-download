package cn.dousave.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;

public final class YuanbaoLoginActivity extends Activity {
    static final int REQUEST_LOGIN = 204;
    private WebView browser;

    static String cookie() {
        return CookieManager.getInstance().getCookie(WeChatChannels.PARSE_URL);
    }

    static void clearSession() {
        WebLoginCookies.clear("yuanbao.tencent.com", WeChatChannels.LOGIN_URL, WeChatChannels.PARSE_URL);
        WebLoginCookies.clear("tencent.com", WeChatChannels.LOGIN_URL);
        WebStorage.getInstance().deleteOrigin("https://yuanbao.tencent.com");
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        Button done = new Button(this);
        done.setText("完成元宝登录");
        done.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                if (!WeChatChannels.hasSession(cookie())) {
                    Toast.makeText(YuanbaoLoginActivity.this, "请先在下方腾讯元宝页面完成登录", Toast.LENGTH_LONG).show();
                    return;
                }
                CookieManager.getInstance().flush();
                setResult(RESULT_OK);
                finish();
            }
        });
        layout.addView(done);
        browser = new WebView(this);
        browser.getSettings().setJavaScriptEnabled(true);
        browser.getSettings().setDomStorageEnabled(true);
        browser.getSettings().setAllowFileAccess(false);
        browser.getSettings().setAllowContentAccess(false);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(browser, true);
        browser.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (!request.isForMainFrame()) {
                    return false;
                }
                Uri target = request.getUrl();
                String host = target.getHost();
                String scheme = target.getScheme();
                if ("weixin".equals(scheme) || "mqqapi".equals(scheme)) {
                    Intent launch = new Intent(Intent.ACTION_VIEW, target);
                    if ("weixin".equals(scheme)) {
                        launch.setPackage("com.tencent.mm");
                    } else {
                        launch.setPackage("com.tencent.mobileqq");
                    }
                    try {
                        startActivity(launch);
                    } catch (ActivityNotFoundException error) {
                        Toast.makeText(YuanbaoLoginActivity.this, "无法打开对应的腾讯登录应用", Toast.LENGTH_SHORT).show();
                    }
                    return true;
                }
                return !"https".equals(scheme) || target.getUserInfo() != null || !("yuanbao.tencent.com".equals(host)
                    || "graph.qq.com".equals(host) || "accounts.qq.com".equals(host)
                    || ShareLink.belongs(host, "ptlogin2.qq.com") || ShareLink.belongs(host, "weixin.qq.com"));
            }
        });
        layout.addView(browser, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(layout);
        browser.loadUrl(WeChatChannels.LOGIN_URL);
    }

    @Override
    protected void onDestroy() {
        browser.destroy();
        super.onDestroy();
    }
}
