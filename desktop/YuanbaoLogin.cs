using System;
using System.Collections.Generic;
using System.Drawing;
using System.IO;
using System.Text;
using System.Threading.Tasks;
using System.Windows.Forms;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;

internal sealed class YuanbaoLogin : Form
{
    private const string LoginUrl = "https://yuanbao.tencent.com/";
    private const string ParseUrl = LoginUrl + "api/weixin/get_parse_result";
    private readonly string action;
    private readonly string profile;
    private readonly WebView2 browser = new WebView2();
    private readonly Button done = new Button();
    private int result = 2;

    [STAThread]
    private static int Main(string[] args)
    {
        if (args.Length != 2 || (args[0] != "login" && args[0] != "session" && args[0] != "clear"))
        {
            return 3;
        }
        Application.EnableVisualStyles();
        Application.SetCompatibleTextRenderingDefault(false);
        using (YuanbaoLogin window = new YuanbaoLogin(args[0], args[1]))
        {
            Application.Run(window);
            return window.result;
        }
    }

    private YuanbaoLogin(string action, string profile)
    {
        this.action = action;
        this.profile = profile;
        Text = "微信视频号 - 腾讯元宝登录";
        Width = 900;
        Height = 720;
        StartPosition = FormStartPosition.CenterScreen;
        browser.Dock = DockStyle.Fill;
        Controls.Add(browser);
        if (action == "login")
        {
            done.Text = "完成元宝登录";
            done.Dock = DockStyle.Top;
            done.Height = 42;
            done.Enabled = false;
            done.Click += CompleteLogin;
            Controls.Add(done);
        }
        else
        {
            ShowInTaskbar = false;
            Opacity = 0;
        }
        Shown += Initialize;
    }

    private async void Initialize(object sender, EventArgs args)
    {
        try
        {
            CoreWebView2Environment environment = await CoreWebView2Environment.CreateAsync(null, profile);
            await browser.EnsureCoreWebView2Async(environment);
            if (action == "session")
            {
                string session = await ReadSession();
                using (StreamWriter output = new StreamWriter(Console.OpenStandardOutput(), new UTF8Encoding(false)))
                {
                    output.Write(session);
                }
                result = 0;
                Close();
                return;
            }
            if (action == "clear")
            {
                await browser.CoreWebView2.Profile.ClearBrowsingDataAsync(CoreWebView2BrowsingDataKinds.AllProfile);
                result = 0;
                Close();
                return;
            }
            ConfigureBrowser(browser);
            browser.CoreWebView2.Navigate(LoginUrl);
            done.Enabled = true;
        }
        catch (Exception)
        {
            result = 3;
            Close();
        }
    }

    private static bool Allowed(string address)
    {
        Uri uri;
        if (!Uri.TryCreate(address, UriKind.Absolute, out uri) || uri.Scheme != "https" || !uri.IsDefaultPort
            || uri.UserInfo.Length != 0)
        {
            return false;
        }
        string host = uri.Host;
        return host == "yuanbao.tencent.com" || host == "graph.qq.com" || host == "accounts.qq.com"
            || host == "weixin.qq.com" || host.EndsWith(".weixin.qq.com", StringComparison.OrdinalIgnoreCase)
            || host == "ptlogin2.qq.com" || host.EndsWith(".ptlogin2.qq.com", StringComparison.OrdinalIgnoreCase);
    }

    private void ConfigureBrowser(WebView2 view)
    {
        view.CoreWebView2.Settings.AreDevToolsEnabled = false;
        view.CoreWebView2.Settings.AreDefaultContextMenusEnabled = false;
        view.CoreWebView2.NavigationStarting += delegate(object sender, CoreWebView2NavigationStartingEventArgs args)
        {
            args.Cancel = !Allowed(args.Uri);
        };
        view.CoreWebView2.NewWindowRequested += OpenLoginPopup;
    }

    private async void OpenLoginPopup(object sender, CoreWebView2NewWindowRequestedEventArgs args)
    {
        args.Handled = true;
        if (args.Uri != "about:blank" && !Allowed(args.Uri))
        {
            return;
        }
        CoreWebView2Deferral deferral = args.GetDeferral();
        Form popup = new Form();
        try
        {
            popup.Text = "腾讯账号登录";
            popup.ClientSize = new Size(600, 620);
            popup.StartPosition = FormStartPosition.CenterParent;
            WebView2 page = new WebView2();
            page.Dock = DockStyle.Fill;
            popup.Controls.Add(page);
            await page.EnsureCoreWebView2Async(browser.CoreWebView2.Environment);
            ConfigureBrowser(page);
            page.CoreWebView2.WindowCloseRequested += delegate { popup.Close(); };
            args.NewWindow = page.CoreWebView2;
            popup.Show(this);
        }
        catch (Exception)
        {
            popup.Dispose();
        }
        finally
        {
            deferral.Complete();
        }
    }

    private async Task<string> ReadSession()
    {
        List<CoreWebView2Cookie> cookies = await browser.CoreWebView2.CookieManager.GetCookiesAsync(ParseUrl);
        List<string> values = new List<string>();
        bool hasUser = false;
        bool hasToken = false;
        foreach (CoreWebView2Cookie cookie in cookies)
        {
            if (!cookie.Name.StartsWith("hy_", StringComparison.Ordinal) || cookie.Value.Length == 0)
            {
                continue;
            }
            values.Add(cookie.Name + "=" + cookie.Value);
            hasUser = hasUser || cookie.Name == "hy_user";
            hasToken = hasToken || cookie.Name == "hy_token";
        }
        string session = string.Join("; ", values);
        if (hasUser && hasToken && Encoding.UTF8.GetByteCount(session) <= 3072)
        {
            return session;
        }
        return "";
    }

    private async void CompleteLogin(object sender, EventArgs args)
    {
        try
        {
            if ((await ReadSession()).Length == 0)
            {
                MessageBox.Show(this, "请先在下方腾讯元宝页面完成登录。", "微信视频号");
                return;
            }
            result = 0;
            Close();
        }
        catch (Exception)
        {
            MessageBox.Show(this, "暂时无法读取元宝登录状态，请重试。", "微信视频号");
        }
    }
}
