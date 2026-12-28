package com.akhm.badass;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.util.TypedValue;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.MimeTypeMap;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ServiceWorkerClient;
import android.webkit.ServiceWorkerController;
import android.webkit.SslErrorHandler;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import com.wireguard.android.backend.GoBackend;
import com.wireguard.android.backend.Tunnel;
import com.wireguard.config.Config;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {

    private static final String HOME_URL = "https://venice.ai/chat/agent";
    private static final int FILE_CHOOSER_RC = 1001;
    private static final int VPN_PREPARE_RC = 1002;
    private static final int VPN_IMPORT_RC = 1003;
    private static final long TOOLBAR_HIDE_MS = 3500L;
    private static final int MAX_BLOCKED_REDIRECTS = 2;
    private static final int MAX_RENDER_CRASHES = 2;

    private static final String[] BLOCKED = {
            "google-analytics.com", "googletagmanager.com", "doubleclick.net",
            "connect.facebook.net", "hotjar.com", "mixpanel.com",
            "segment.io", "segment.com", "amplitude.com",
            "posthog.com", "sentry.io", "datadoghq.com", "clarity.ms"
    };

    // {model, androidVer, chromeMajor, gpuVendor, gpuRenderer, width, height, dpr, cores, memGb}
    private static final String[][] PROFILES = {
            {"Pixel 8", "14", "159", "ARM", "Mali-G715", "412", "915", "2.625", "8", "8"},
            {"SM-S921B", "14", "160", "Qualcomm", "Adreno (TM) 750", "360", "780", "3", "8", "8"},
            {"CPH2581", "14", "159", "Qualcomm", "Adreno (TM) 750", "412", "919", "3.5", "8", "12"},
            {"Pixel 7a", "13", "159", "ARM", "Mali-G710 MC10", "412", "915", "2.625", "8", "8"},
            {"SM-A556B", "14", "160", "Samsung Electronics Co., Ltd.", "Xclipse 530", "384", "854", "2.8125", "8", "8"},
            {"2311DRK48G", "14", "160", "ARM", "Mali-G615 MC6", "393", "873", "2.75", "8", "8"},
            {"A065", "14", "159", "Qualcomm", "Adreno (TM) 730", "412", "915", "2.625", "8", "8"},
            {"XT2403-2", "15", "160", "Qualcomm", "Adreno (TM) 735", "412", "915", "2.625", "8", "12"}
    };

    private static final SecureRandom RNG = new SecureRandom();
    private static volatile boolean swConfigured;

    private FrameLayout webContainer;
    private LinearLayout toolbar;
    private FrameLayout handle;
    private LinearLayout offlineOverlay;
    private TextView vpnBtn;
    private WebView webView;

    private String lastAllowedUrl = HOME_URL;
    private ValueCallback<Uri[]> uploadCallback;
    private OnBackInvokedCallback backCallback;
    private boolean backRegistered;
    private int renderCrashCount;

    private int profileIdx;
    private int noiseSeed;
    private int chromePatch;

    private GoBackend wgBackend;
    private final Tunnel wgTunnel = new Tunnel() {
        @Override
        public String getName() {
            return "badass";
        }

        @Override
        public void onStateChange(State newState) {
            boolean up = newState == State.UP;
            vpnConnected = up;
            runOnUiThread(() -> updateVpnButton(up));
        }
    };
    private final ExecutorService vpnExec = Executors.newSingleThreadExecutor();
    private volatile boolean vpnConnected;
    private int vpnIdx;
    private Runnable pendingAfterVpnGrant;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hideToolbarTask = this::hideToolbar;

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        loadOrCreateIdentity();
        vpnIdx = getSharedPreferences("p", MODE_PRIVATE).getInt("v", 0);
        wgBackend = new GoBackend(getApplicationContext());

        getWindow().getDecorView().setBackgroundColor(Color.BLACK);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().setDecorFitsSystemWindows(false);
        }
        buildUi();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.setSystemBarsAppearance(0,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
        }
        mountWebView(lastAllowedUrl);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(hideToolbarTask);
        if (webView != null) webView.onPause();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) webView.onResume();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(hideToolbarTask);
        cancelPendingUpload();
        updateBackHandler(false);
        if (isFinishing() && vpnConnected) {
            vpnExec.execute(() -> {
                try {
                    wgBackend.setState(wgTunnel, Tunnel.State.DOWN, null);
                } catch (Throwable ignored) {
                }
            });
        }
        vpnExec.shutdown();
        if (webView != null) {
            webContainer.removeView(webView);
            webView.stopLoading();
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == VPN_PREPARE_RC) {
            Runnable action = pendingAfterVpnGrant;
            pendingAfterVpnGrant = null;
            if (resultCode == RESULT_OK && action != null) {
                action.run();
            } else {
                Toast.makeText(this, "VPN permission denied", Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if (requestCode == VPN_IMPORT_RC) {
            if (resultCode == RESULT_OK && data != null) {
                importWgConfigs(data);
            }
            return;
        }
        if (requestCode != FILE_CHOOSER_RC) {
            super.onActivityResult(requestCode, resultCode, data);
            return;
        }
        ValueCallback<Uri[]> cb = uploadCallback;
        if (cb == null) return;
        uploadCallback = null;

        Uri[] result = null;
        if (resultCode == RESULT_OK && data != null) {
            ClipData clip = data.getClipData();
            if (clip != null && clip.getItemCount() > 0) {
                ArrayList<Uri> uris = new ArrayList<>(clip.getItemCount());
                for (int i = 0; i < clip.getItemCount(); i++) {
                    Uri u = clip.getItemAt(i).getUri();
                    if (u != null) uris.add(u);
                }
                if (!uris.isEmpty()) result = uris.toArray(new Uri[0]);
            } else if (data.getData() != null) {
                result = new Uri[]{data.getData()};
            } else {
                result = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
            }
        }
        cb.onReceiveValue(result);
    }

    // --- Built-in WireGuard VPN ---

    private File wgDir() {
        File d = new File(getFilesDir(), "wg");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private File[] listWgConfigs() {
        File[] files = wgDir().listFiles((dir, name) -> name.endsWith(".conf"));
        if (files == null || files.length == 0) return new File[0];
        Arrays.sort(files, Comparator.comparing(File::getName));
        return files;
    }

    @SuppressWarnings("deprecation")
    private void openWgConfigPicker() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(i, VPN_IMPORT_RC);
        } catch (Throwable ignored) {
            Toast.makeText(this, "No file picker available", Toast.LENGTH_SHORT).show();
        }
    }

    private void importWgConfigs(Intent data) {
        ArrayList<Uri> uris = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                Uri u = clip.getItemAt(i).getUri();
                if (u != null) uris.add(u);
            }
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        if (uris.isEmpty()) return;

        int imported = 0;
        for (Uri u : uris) {
            try (InputStream in = getContentResolver().openInputStream(u)) {
                if (in == null) continue;
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
                byte[] raw = bos.toByteArray();
                // Validate WireGuard config before saving
                Config.parse(new ByteArrayInputStream(raw));
                String name = resolveFileName(u);
                if (!name.endsWith(".conf")) name = name + ".conf";
                name = name.replaceAll("[^a-zA-Z0-9._-]", "_");
                try (FileOutputStream out = new FileOutputStream(new File(wgDir(), name))) {
                    out.write(raw);
                }
                imported++;
            } catch (Throwable ignored) {
            }
        }

        if (imported == 0) {
            Toast.makeText(this, "Invalid WireGuard .conf file", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(this, "Imported " + imported + " VPN config(s)", Toast.LENGTH_SHORT).show();
        if (!vpnConnected) {
            connectVpn(false, null);
        }
    }

    private String resolveFileName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && !n.trim().isEmpty()) return n;
            }
        } catch (Throwable ignored) {
        }
        return "wg_" + System.currentTimeMillis() + ".conf";
    }

    private void toggleVpn() {
        File[] configs = listWgConfigs();
        if (configs.length == 0) {
            Toast.makeText(this, "Pick WireGuard .conf file(s) to import", Toast.LENGTH_SHORT).show();
            openWgConfigPicker();
            return;
        }
        if (vpnConnected) {
            disconnectVpn();
        } else {
            connectVpn(false, null);
        }
    }

    @SuppressWarnings("deprecation")
    private void connectVpn(boolean rotateNext, Runnable onDone) {
        File[] configs = listWgConfigs();
        if (configs.length == 0) {
            if (onDone != null) onDone.run();
            return;
        }
        Intent prep = GoBackend.VpnService.prepare(this);
        if (prep != null) {
            pendingAfterVpnGrant = () -> connectVpn(rotateNext, onDone);
            startActivityForResult(prep, VPN_PREPARE_RC);
            return;
        }

        if (rotateNext && configs.length > 1) {
            vpnIdx = (vpnIdx + 1) % configs.length;
        } else if (vpnIdx < 0 || vpnIdx >= configs.length) {
            vpnIdx = 0;
        }
        getSharedPreferences("p", MODE_PRIVATE).edit().putInt("v", vpnIdx).apply();
        File target = configs[vpnIdx];
        String label = target.getName().replace(".conf", "");

        vpnExec.execute(() -> {
            try {
                Config cfg;
                try (FileInputStream fis = new FileInputStream(target)) {
                    cfg = Config.parse(fis);
                }
                if (vpnConnected) {
                    wgBackend.setState(wgTunnel, Tunnel.State.DOWN, null);
                }
                wgBackend.setState(wgTunnel, Tunnel.State.UP, cfg);
                vpnConnected = true;
                runOnUiThread(() -> {
                    updateVpnButton(true);
                    Toast.makeText(this, "VPN ON · " + label, Toast.LENGTH_SHORT).show();
                    if (onDone != null) onDone.run();
                });
            } catch (Throwable e) {
                vpnConnected = false;
                runOnUiThread(() -> {
                    updateVpnButton(false);
                    Toast.makeText(this, "VPN failed: " + label, Toast.LENGTH_SHORT).show();
                    if (onDone != null) onDone.run();
                });
            }
        });
    }

    private void disconnectVpn() {
        vpnExec.execute(() -> {
            try {
                wgBackend.setState(wgTunnel, Tunnel.State.DOWN, null);
            } catch (Throwable ignored) {
            }
            vpnConnected = false;
            runOnUiThread(() -> {
                updateVpnButton(false);
                Toast.makeText(this, "VPN OFF", Toast.LENGTH_SHORT).show();
            });
        });
    }

    private void updateVpnButton(boolean connected) {
        if (vpnBtn == null) return;
        vpnBtn.setText(connected ? "VPN ●" : "VPN");
        vpnBtn.setTextColor(connected ? 0xFF4ADE80 : Color.WHITE);
    }

    // --- Identity & Spoofing ---

    private void loadOrCreateIdentity() {
        SharedPreferences sp = getSharedPreferences("p", MODE_PRIVATE);
        profileIdx = sp.getInt("i", -1);
        noiseSeed = sp.getInt("s", 0);
        chromePatch = sp.getInt("c", 0);
        if (profileIdx < 0 || profileIdx >= PROFILES.length || noiseSeed == 0) {
            rollIdentity(false);
        }
    }

    private void rollIdentity(boolean notifyAndReload) {
        int next = RNG.nextInt(PROFILES.length);
        if (PROFILES.length > 1 && next == profileIdx) {
            next = (next + 1 + RNG.nextInt(PROFILES.length - 1)) % PROFILES.length;
        }
        profileIdx = next;
        noiseSeed = 1 + RNG.nextInt(999999);
        chromePatch = 10 + RNG.nextInt(180);

        getSharedPreferences("p", MODE_PRIVATE).edit()
                .putInt("i", profileIdx)
                .putInt("s", noiseSeed)
                .putInt("c", chromePatch)
                .apply();

        if (notifyAndReload) {
            Runnable resetAndLoad = () -> {
                CookieManager cm = CookieManager.getInstance();
                cm.removeAllCookies(null);
                cm.flush();
                WebStorage.getInstance().deleteAllData();
                renderCrashCount = 0;

                String[] p = PROFILES[profileIdx];
                Toast.makeText(this, p[0] + " · Android " + p[1] + " · #" + noiseSeed, Toast.LENGTH_SHORT).show();
                if (webView == null) {
                    mountWebView(HOME_URL);
                } else {
                    webView.clearCache(true);
                    webView.clearHistory();
                    webView.clearFormData();
                    webView.getSettings().setUserAgentString(buildUserAgent());
                    webView.loadUrl(HOME_URL);
                }
            };

            if (vpnConnected && listWgConfigs().length > 0) {
                connectVpn(true, resetAndLoad);
            } else {
                resetAndLoad.run();
            }
        }
    }

    private String buildUserAgent() {
        String[] p = PROFILES[profileIdx];
        return "Mozilla/5.0 (Linux; Android " + p[1] + "; " + p[0]
                + ") AppleWebKit/537.36 (KHTML, like Gecko) Chrome/"
                + p[2] + ".0.0." + chromePatch + " Mobile Safari/537.36";
    }

    private String buildSpoofScript() {
        String[] p = PROFILES[profileIdx];
        int delta = 1 + (noiseSeed % 7);
        return "(function(){if(window.__s)return;window.__s=1;try{"
                + "var d=Object.defineProperty,np=Navigator.prototype,sp=Screen.prototype;"
                + "d(np,'hardwareConcurrency',{configurable:true,get:function(){return " + p[8] + ";}});"
                + "d(np,'deviceMemory',{configurable:true,get:function(){return " + p[9] + ";}});"
                + "d(np,'platform',{configurable:true,get:function(){return 'Linux armv8l';}});"
                + "d(np,'maxTouchPoints',{configurable:true,get:function(){return 5;}});"
                + "d(sp,'width',{configurable:true,get:function(){return " + p[5] + ";}});"
                + "d(sp,'height',{configurable:true,get:function(){return " + p[6] + ";}});"
                + "d(sp,'availWidth',{configurable:true,get:function(){return " + p[5] + ";}});"
                + "d(sp,'availHeight',{configurable:true,get:function(){return " + p[6] + ";}});"
                + "d(window,'devicePixelRatio',{configurable:true,get:function(){return " + p[7] + ";}});"
                + "function hw(C){if(!C)return;var gp=C.prototype.getParameter;"
                + "C.prototype.getParameter=function(k){"
                + "if(k===37445)return '" + p[3] + "';"
                + "if(k===37446)return '" + p[4] + "';"
                + "return gp.call(this,k);};}"
                + "hw(window.WebGLRenderingContext);hw(window.WebGL2RenderingContext);"
                + "var o=HTMLCanvasElement.prototype.toDataURL;"
                + "HTMLCanvasElement.prototype.toDataURL=function(){"
                + "try{if(this.width>0&&this.height>0){"
                + "var t=document.createElement('canvas');t.width=this.width;t.height=this.height;"
                + "var c=t.getContext('2d');if(c){c.drawImage(this,0,0);"
                + "var i=c.getImageData(0,0,1,1);i.data[0]=(i.data[0]+" + delta + ")&255;"
                + "c.putImageData(i,0,0);return o.apply(t,arguments);}}}catch(e){}"
                + "return o.apply(this,arguments);};"
                + "}catch(e){}})();";
    }

    // --- UI & WebView ---

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        root.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                int mask = WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout()
                        | WindowInsets.Type.ime();
                Insets b = insets.getInsets(mask);
                view.setPadding(b.left, b.top, b.right, b.bottom);
                return new WindowInsets.Builder(insets).setInsets(mask, Insets.NONE).build();
            } else {
                DisplayCutout cutout = insets.getDisplayCutout();
                @SuppressWarnings("deprecation")
                int l = Math.max(insets.getSystemWindowInsetLeft(), cutout != null ? cutout.getSafeInsetLeft() : 0);
                @SuppressWarnings("deprecation")
                int t = Math.max(insets.getSystemWindowInsetTop(), cutout != null ? cutout.getSafeInsetTop() : 0);
                @SuppressWarnings("deprecation")
                int r = Math.max(insets.getSystemWindowInsetRight(), cutout != null ? cutout.getSafeInsetRight() : 0);
                @SuppressWarnings("deprecation")
                int b = Math.max(insets.getSystemWindowInsetBottom(), cutout != null ? cutout.getSafeInsetBottom() : 0);
                view.setPadding(l, t, r, b);
                @SuppressWarnings("deprecation")
                WindowInsets consumed = insets.consumeSystemWindowInsets();
                return consumed;
            }
        });

        webContainer = new FrameLayout(this);
        webContainer.setBackgroundColor(Color.BLACK);
        webContainer.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.addView(webContainer);

        offlineOverlay = buildOfflineOverlay();
        root.addView(offlineOverlay);

        toolbar = buildToolbar();
        root.addView(toolbar);

        handle = buildHandle();
        root.addView(handle);

        setContentView(root);
        root.requestApplyInsets();
    }

    @SuppressLint("SetJavaScriptEnabled")
    @SuppressWarnings("deprecation")
    private void mountWebView(String url) {
        WebView wv = new WebView(this) {
            @Override
            public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
                InputConnection ic = super.onCreateInputConnection(outAttrs);
                if (outAttrs != null) {
                    outAttrs.imeOptions |= EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
                }
                return ic;
            }
        };
        wv.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        wv.setBackgroundColor(Color.BLACK);

        WebSettings s = wv.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setGeolocationEnabled(false);
        s.setSupportMultipleWindows(false);
        s.setUserAgentString(buildUserAgent());

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(wv, false);

        configureServiceWorker();

        wv.setWebViewClient(new WebViewClient() {
            private boolean mainFrameFailed;
            private int blockedRedirects;

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                return req.isForMainFrame() && !isAllowedMainFrame(req.getUrl());
            }

            @Override
            public void onPageStarted(WebView view, String u, Bitmap favicon) {
                String target = u != null ? u : view.getUrl();
                if (target != null && !"about:blank".equals(target) && !isAllowedMainFrame(target)) {
                    view.stopLoading();
                    if (++blockedRedirects <= MAX_BLOCKED_REDIRECTS) {
                        view.loadUrl(HOME_URL);
                    } else {
                        mainFrameFailed = true;
                        offlineOverlay.setVisibility(View.VISIBLE);
                    }
                    return;
                }
                mainFrameFailed = false;
                view.evaluateJavascript(buildSpoofScript(), null);
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                if (req.isForMainFrame() && !isAllowedMainFrame(req.getUrl())) {
                    return forbiddenResponse();
                }
                return isBlocked(req.getUrl()) ? emptyResponse() : null;
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError err) {
                if (req.isForMainFrame()
                        && isAllowedMainFrame(req.getUrl())
                        && isOfflineError(err.getErrorCode())) {
                    mainFrameFailed = true;
                    offlineOverlay.setVisibility(View.VISIBLE);
                }
            }

            @Override
            public void onPageFinished(WebView view, String u) {
                updateBackHandler(view.canGoBack());
                if (!mainFrameFailed && u != null && !"about:blank".equals(u) && isAllowedMainFrame(u)) {
                    blockedRedirects = 0;
                    view.evaluateJavascript(buildSpoofScript(), null);
                    renderCrashCount = 0;
                    lastAllowedUrl = u;
                    offlineOverlay.setVisibility(View.GONE);
                }
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String u, boolean isReload) {
                updateBackHandler(view.canGoBack());
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler h, SslError error) {
                h.cancel();
            }

            @Override
            public boolean onRenderProcessGone(WebView deadView, RenderProcessGoneDetail detail) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || webView != deadView) return;
                    cancelPendingUpload();
                    updateBackHandler(false);
                    webContainer.removeView(deadView);
                    deadView.destroy();
                    webView = null;
                    if (++renderCrashCount <= MAX_RENDER_CRASHES) {
                        mountWebView(renderCrashCount == 1 ? lastAllowedUrl : HOME_URL);
                    } else {
                        offlineOverlay.setVisibility(View.VISIBLE);
                    }
                });
                return true;
            }
        });

        wv.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(PermissionRequest request) {
                request.deny();
            }

            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback cb) {
                cb.invoke(origin, false, false);
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
                return openFileChooser(cb, params);
            }
        });

        webContainer.addView(wv);
        webView = wv;
        offlineOverlay.setVisibility(View.GONE);
        wv.loadUrl(isAllowedMainFrame(url) ? url : HOME_URL);
    }

    @SuppressWarnings("deprecation")
    private boolean openFileChooser(ValueCallback<Uri[]> cb, WebChromeClient.FileChooserParams params) {
        cancelPendingUpload();
        uploadCallback = cb;

        boolean multi = params.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE;
        String[] rawTypes = params.getAcceptTypes();
        ArrayList<String> valid = new ArrayList<>();
        if (rawTypes != null) {
            MimeTypeMap map = MimeTypeMap.getSingleton();
            for (String t : rawTypes) {
                if (t == null) continue;
                String trimmed = t.trim();
                String mime = null;
                if (trimmed.indexOf('/') >= 0) {
                    mime = trimmed;
                } else if (trimmed.startsWith(".") && trimmed.length() > 1) {
                    mime = map.getMimeTypeFromExtension(trimmed.substring(1).toLowerCase(Locale.ROOT));
                }
                if (mime != null && !valid.contains(mime)) {
                    valid.add(mime);
                }
            }
        }

        Intent intent;
        try {
            intent = params.createIntent();
            if (multi) intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            if (valid.size() == 1) {
                intent.setType(valid.get(0));
            } else if (valid.size() > 1) {
                intent.setType("*/*");
                intent.putExtra(Intent.EXTRA_MIME_TYPES, valid.toArray(new String[0]));
            }
        } catch (Throwable ignored) {
            intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType(valid.size() == 1 ? valid.get(0) : "*/*");
            if (valid.size() > 1) {
                intent.putExtra(Intent.EXTRA_MIME_TYPES, valid.toArray(new String[0]));
            }
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multi);
        }

        try {
            startActivityForResult(intent, FILE_CHOOSER_RC);
        } catch (Throwable ignored) {
            cancelPendingUpload();
        }
        return true;
    }

    private void cancelPendingUpload() {
        ValueCallback<Uri[]> pending = uploadCallback;
        if (pending != null) {
            uploadCallback = null;
            pending.onReceiveValue(null);
        }
    }

    private FrameLayout buildHandle() {
        View pill = new View(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(2));
        pill.setBackground(bg);
        pill.setAlpha(0.55f);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                dp(40), dp(4), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        plp.topMargin = dp(8);
        pill.setLayoutParams(plp);

        FrameLayout f = new FrameLayout(this);
        f.setContentDescription("Menu");
        f.setClickable(true);
        f.setFocusable(true);
        f.setLayoutParams(new FrameLayout.LayoutParams(
                dp(88), dp(48), Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        f.addView(pill);
        f.setOnClickListener(v -> showToolbar());
        return f;
    }

    private LinearLayout buildToolbar() {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.BLACK);
        bg.setStroke(dp(1), Color.WHITE);
        bg.setCornerRadius(dp(6));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(bg);
        bar.setVisibility(View.GONE);
        bar.setPadding(dp(4), 0, dp(4), 0);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lp.topMargin = dp(8);
        bar.setLayoutParams(lp);

        bar.addView(makeBtn("Home", false, () -> {
            offlineOverlay.setVisibility(View.GONE);
            renderCrashCount = 0;
            if (webView != null) webView.loadUrl(HOME_URL);
            else mountWebView(HOME_URL);
            scheduleHideToolbar();
        }));
        bar.addView(makeDivider());
        bar.addView(makeBtn("Reload", false, () -> {
            offlineOverlay.setVisibility(View.GONE);
            if (webView == null) {
                renderCrashCount = 0;
                mountWebView(lastAllowedUrl);
            } else if (isAllowedMainFrame(webView.getUrl())) {
                webView.reload();
            } else {
                webView.loadUrl(HOME_URL);
            }
            scheduleHideToolbar();
        }));
        bar.addView(makeDivider());
        bar.addView(makeBtn("New ID", true, () -> {
            offlineOverlay.setVisibility(View.GONE);
            rollIdentity(true);
            scheduleHideToolbar();
        }));
        bar.addView(makeDivider());
        vpnBtn = makeBtn("VPN", true, () -> {
            toggleVpn();
            scheduleHideToolbar();
        });
        vpnBtn.setOnLongClickListener(v -> {
            openWgConfigPicker();
            scheduleHideToolbar();
            return true;
        });
        bar.addView(vpnBtn);

        return bar;
    }

    private View makeDivider() {
        View div = new View(this);
        div.setBackgroundColor(Color.WHITE);
        div.setAlpha(0.35f);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(1), dp(18));
        dlp.gravity = Gravity.CENTER_VERTICAL;
        div.setLayoutParams(dlp);
        return div;
    }

    private TextView makeBtn(String label, boolean bold, Runnable action) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setMinHeight(dp(48));
        tv.setMinWidth(dp(48));
        tv.setPadding(dp(12), dp(12), dp(12), dp(12));
        tv.setClickable(true);
        tv.setFocusable(true);
        tv.setOnClickListener(v -> action.run());
        return tv;
    }

    private LinearLayout buildOfflineOverlay() {
        TextView title = new TextView(this);
        title.setText("Offline");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);

        TextView msg = new TextView(this);
        msg.setText("Unable to reach Venice.");
        msg.setTextColor(Color.WHITE);
        msg.setAlpha(0.75f);
        msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        msg.setGravity(Gravity.CENTER);
        msg.setPadding(0, dp(8), 0, dp(20));

        TextView retry = new TextView(this);
        retry.setText("Retry");
        retry.setTextColor(Color.BLACK);
        retry.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        retry.setTypeface(Typeface.DEFAULT_BOLD);
        retry.setGravity(Gravity.CENTER);
        retry.setMinHeight(dp(48));
        retry.setMinWidth(dp(48));
        GradientDrawable rbg = new GradientDrawable();
        rbg.setColor(Color.WHITE);
        rbg.setCornerRadius(dp(6));
        retry.setBackground(rbg);
        retry.setPadding(dp(24), dp(12), dp(24), dp(12));
        retry.setClickable(true);
        retry.setFocusable(true);
        retry.setOnClickListener(v -> {
            offlineOverlay.setVisibility(View.GONE);
            if (webView == null) {
                renderCrashCount = 0;
                mountWebView(lastAllowedUrl);
            } else if (isAllowedMainFrame(webView.getUrl())) {
                webView.reload();
            } else {
                webView.loadUrl(lastAllowedUrl);
            }
        });

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(Color.BLACK);
        box.setVisibility(View.GONE);
        box.setClickable(true);
        box.setFocusable(true);
        int p = dp(24);
        box.setPadding(p, p, p, p);
        box.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        box.addView(title);
        box.addView(msg);
        box.addView(retry);
        return box;
    }

    private void showToolbar() {
        handle.setVisibility(View.GONE);
        toolbar.setVisibility(View.VISIBLE);
        scheduleHideToolbar();
    }

    private void hideToolbar() {
        handler.removeCallbacks(hideToolbarTask);
        toolbar.setVisibility(View.GONE);
        handle.setVisibility(View.VISIBLE);
    }

    private void scheduleHideToolbar() {
        handler.removeCallbacks(hideToolbarTask);
        handler.postDelayed(hideToolbarTask, TOOLBAR_HIDE_MS);
    }

    private void updateBackHandler(boolean enabled) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        if (enabled && !backRegistered) {
            if (backCallback == null) {
                backCallback = () -> {
                    if (webView != null && webView.canGoBack()) {
                        webView.goBack();
                    } else {
                        updateBackHandler(false);
                        finish();
                    }
                };
            }
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
            backRegistered = true;
        } else if (!enabled && backRegistered) {
            if (backCallback != null) {
                getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
            }
            backRegistered = false;
        }
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private static void configureServiceWorker() {
        if (swConfigured) return;
        synchronized (MainActivity.class) {
            if (swConfigured) return;
            try {
                ServiceWorkerController.getInstance().setServiceWorkerClient(new ServiceWorkerClient() {
                    @Override
                    public WebResourceResponse shouldInterceptRequest(WebResourceRequest req) {
                        return isBlocked(req.getUrl()) ? emptyResponse() : null;
                    }
                });
                swConfigured = true;
            } catch (Throwable ignored) {
            }
        }
    }

    private static boolean isOfflineError(int code) {
        switch (code) {
            case WebViewClient.ERROR_HOST_LOOKUP:
            case WebViewClient.ERROR_CONNECT:
            case WebViewClient.ERROR_TIMEOUT:
            case WebViewClient.ERROR_IO:
            case WebViewClient.ERROR_PROXY_AUTHENTICATION:
            case WebViewClient.ERROR_FAILED_SSL_HANDSHAKE:
            case WebViewClient.ERROR_REDIRECT_LOOP:
            case WebViewClient.ERROR_TOO_MANY_REQUESTS:
                return true;
            default:
                return false;
        }
    }

    private static boolean isAllowedMainFrame(String url) {
        return url != null && !url.isEmpty() && isAllowedMainFrame(Uri.parse(url));
    }

    private static boolean isAllowedMainFrame(Uri uri) {
        if (uri == null) return false;
        String scheme = uri.getScheme();
        if (scheme == null || !"https".equalsIgnoreCase(scheme)) return false;
        if (uri.getUserInfo() != null) return false;
        int port = uri.getPort();
        if (port != -1 && port != 443) return false;

        String host = uri.getHost();
        if (host == null || host.isEmpty()) return false;
        host = host.toLowerCase(Locale.ROOT);
        if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        if (host.isEmpty() || host.startsWith(".") || host.contains("..")
                || host.startsWith("-") || host.endsWith("-")
                || host.contains(".-") || host.contains("-.")) {
            return false;
        }
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '.' || c == '-';
            if (!ok) return false;
        }
        return "venice.ai".equals(host) || host.endsWith(".venice.ai");
    }

    private static boolean isBlocked(Uri uri) {
        if (uri == null) return false;
        String host = uri.getHost();
        if (host == null || host.isEmpty()) return false;
        host = host.toLowerCase(Locale.ROOT);
        int end = host.length();
        while (end > 0 && (host.charAt(end - 1) == '.' || host.charAt(end - 1) == '\\')) end--;
        if (end == 0) return false;
        if (end != host.length()) host = host.substring(0, end);
        if ("venice.ai".equals(host) || host.endsWith(".venice.ai")
                || "challenges.cloudflare.com".equals(host)) {
            return false;
        }
        for (String d : BLOCKED) {
            if (host.equals(d) || (host.endsWith(d) && host.charAt(host.length() - d.length() - 1) == '.')) {
                return true;
            }
        }
        return false;
    }

    private static WebResourceResponse emptyResponse() {
        return new WebResourceResponse(
                null, null, 204, "No Content", null, new ByteArrayInputStream(new byte[0]));
    }

    private static WebResourceResponse forbiddenResponse() {
        return new WebResourceResponse(
                "text/plain", "utf-8", 403, "Forbidden", null, new ByteArrayInputStream(new byte[0]));
    }
}
