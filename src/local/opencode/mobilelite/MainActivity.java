package local.opencode.mobilelite;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.TrafficStats;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.text.InputType;
import android.text.TextUtils;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.webkit.ClientCertRequest;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final int INK = Color.rgb(22, 22, 22);
    private static final int MUTED = Color.rgb(89, 89, 89);
    private static final String MOBILE_PATH = "/__mobile_lite__/";
    private static final String LAST_ORIGIN = "server_origin";
    private static final int PICK_FILES = 17;
    private static final int SCAN_PAIR = 18;

    // UID counters are cumulative since boot; subtract an in-memory baseline.
    private static long baseRx = TrafficStats.UNSUPPORTED;
    private static long baseTx = TrafficStats.UNSUPPORTED;
    private long lastRx = Long.MIN_VALUE;
    private long lastTx = Long.MIN_VALUE;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable sample = new Runnable() {
        @Override public void run() {
            updateUsage();
            handler.postDelayed(this, 3000);
        }
    };

    private SharedPreferences settings;
    private FrameLayout content;
    private ScrollView dashboard;
    private EditText linkInput;
    private TextView message;
    private TextView usage;
    private TextView savedServer;
    private Button openSaved;
    private Button forget;
    private Button reload;
    private WebView web;
    private String activeOrigin;
    private boolean pairing;
    private boolean failed;
    private boolean forgetting;
    private boolean workspace;
    private boolean resumed;
    private WebView quickWeb;
    private ValueCallback<Uri[]> pendingFiles;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        settings = getSharedPreferences("phone", MODE_PRIVATE);
        getWindow().setStatusBarColor(INK);
        getWindow().setNavigationBarColor(INK);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(251, 251, 251));
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setBackgroundColor(INK);
        toolbar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(10), dp(3), dp(4), dp(3));
        TextView brand = text("OpenCode", 15, true);
        brand.setTextColor(Color.WHITE);
        toolbar.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        toolbar.addView(barButton("Connection", v -> showHome(null)));
        reload = barButton("Reload", v -> {
            if (activeOrigin != null) {
                if (workspace && quickWeb != null) quickWeb.evaluateJavascript("refreshWorkspace()", null);
            }
        });
        toolbar.addView(reload);
        root.addView(toolbar);

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        usage = text("", 13, false);
        usage.setPadding(dp(12), dp(7), dp(12), dp(8));
        usage.setBackgroundColor(Color.rgb(238, 238, 238));
        root.addView(usage, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);

        buildDashboard();
        showHome(null);
        receiveShare(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        receiveShare(intent);
    }

    private void receiveShare(Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) return;
        String shared = intent.getStringExtra(Intent.EXTRA_TEXT);
        intent.removeExtra(Intent.EXTRA_TEXT);
        if (shared != null && (Links.isPairingLink(shared.trim()) || Links.isEnrollmentLink(shared.trim()))) {
            showHome("Link ready. Tap Connect to continue.");
            linkInput.setText(shared.trim());
        } else if (activeOrigin == null) {
            setMessage("Share or paste the complete one-time pairing link from the Windows panel.");
        }
    }

    private void buildDashboard() {
        dashboard = new ScrollView(this);
        dashboard.setFillViewport(true);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(18), dp(16), dp(18), dp(14));
        dashboard.addView(page);
        content.addView(dashboard, new FrameLayout.LayoutParams(-1, -1));

        page.addView(text("Connect to your laptop", 23, true));
        TextView detail = text("For a new phone, choose Enroll phone on the laptop. For a new sign-in, choose Pair phone. Scan the Windows code here or paste its link below.", 15, false);
        detail.setTextColor(MUTED);
        addSpaced(page, detail, 6);
        addSpaced(page, button("Scan QR code", v -> {
            if (!forgetting) startActivityForResult(new Intent(this, PairScannerActivity.class), SCAN_PAIR);
        }), 6);

        linkInput = new EditText(this);
        linkInput.setSingleLine(true);
        linkInput.setHint("Paste pairing link");
        linkInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        linkInput.setSaveEnabled(false);
        if (android.os.Build.VERSION.SDK_INT >= 26) linkInput.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        addSpaced(page, linkInput, 9);
        addSpaced(page, button("Connect", v -> connect()), 2);

        message = text("", 14, true);
        message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        addSpaced(page, message, 5);

        savedServer = text("", 14, false);
        addSpaced(page, savedServer, 12);
        openSaved = button("Open OpenCode", v -> {
            String saved = settings.getString(LAST_ORIGIN, null);
            if (saved != null && saved.equals(Links.origin(saved))) open(saved + "/", saved, false);
        });
        page.addView(openSaved);
        forget = button("Forget server", v -> new AlertDialog.Builder(this)
                .setTitle("Forget this server?")
                .setMessage("This removes the saved address and signs out in this app. It will not turn off remote access on the laptop.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Forget", (d, which) -> forgetServer()).show());
        page.addView(forget);
        addSpaced(page, button("Reset app data counter", v -> {
            baseRx = TrafficStats.getUidRxBytes(Process.myUid());
            baseTx = TrafficStats.getUidTxBytes(Process.myUid());
            lastRx = lastTx = Long.MIN_VALUE;
            updateUsage();
        }), 12);
        addSpaced(page, text("Counts this app's data on Wi-Fi and mobile together since launch or reset.", 13, false), 4);
        page.setFocusableInTouchMode(true);
        page.requestFocus();
    }

    private void connect() {
        if (forgetting) return;
        String url = linkInput.getText().toString().trim();
        if (Links.isEnrollmentLink(url)) {
            linkInput.setText("");
            promptEnrollment(url);
            return;
        }
        if (!Links.isPairingLink(url)) {
            setMessage("Enter the full one-time pairing link from the Windows panel.");
            return;
        }
        linkInput.setText("");
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(linkInput.getWindowToken(), 0);
        open(url, Links.origin(url), true);
    }

    private void promptEnrollment(String url) {
        if (isFinishing() || isDestroyed()) return;
        new AlertDialog.Builder(this).setTitle("Enroll this phone")
                .setMessage("Only continue if this QR is from your own laptop. You never enter your owner password on the phone.")
                .setNegativeButton("Cancel", null).setPositiveButton("Show my code", (d, w) -> sendEnrollment(url)).show();
    }

    private void sendEnrollment(String url) {
        setMessage("Requesting a confirmation code…");
        new Thread(() -> {
            try {
                String code = PhoneKey.requestEnrollment(url).replaceAll("(.{4})(?!$)", "$1-");
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    WebView.clearClientCertPreferences(null);
                    setMessage("Phone confirmation code: " + code + "\nType it into Confirm phone on your laptop. Wait for the laptop to say Phone enrolled.");
                });
            } catch (Exception e) { runOnUiThread(() -> setMessage("Could not reach enrollment. Check the Windows panel before retrying.")); }
        }, "phone-enrollment").start();
    }

    private void open(String url, String origin, boolean isPairing) {
        if (forgetting) return;
        destroyWeb();
        activeOrigin = origin;
        pairing = isPairing;
        failed = false;
        if (!pairing) showWorkspace();
        else if (createPairingWeb()) web.loadUrl(url);
    }

    private boolean createPairingWeb() {
        final String origin = activeOrigin;
        try {
            web = new WebView(this);
        } catch (RuntimeException e) {
            showHome("Android System WebView is unavailable. Enable or update it, then try again.");
            return false;
        }
        WebSettings prefs = web.getSettings();
        prefs.setJavaScriptEnabled(false);
        prefs.setAllowFileAccess(false);
        prefs.setAllowContentAccess(false);
        prefs.setMediaPlaybackRequiresUserGesture(true);
        prefs.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false);
        web.setWebViewClient(new WebViewClient() {
            @Override public void onReceivedClientCertRequest(WebView view, ClientCertRequest request) {
                PhoneKey.respond(request, origin);
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                // Only the pairing navigation needs the network, not the redirected page's assets.
                return request.isForMainFrame() ? null : new WebResourceResponse("text/plain", "UTF-8",
                        new ByteArrayInputStream(new byte[0]));
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return outsideServer(request.getUrl().toString());
            }

            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return outsideServer(url);
            }

            @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) showWebError(view);
            }

            @Override public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse response) {
                if (!request.isForMainFrame()) return;
                if (response.getStatusCode() == 401 && Links.isPairingLink(request.getUrl().toString())) {
                    showWebError(view, "This pairing code expired or was already used. Select Pair phone on the laptop for a new code.");
                } else showWebError(view);
            }

            @Override public void onPageFinished(WebView view, String url) {
                if (view == web && !failed && pairing && origin.equals(Links.origin(url)) && !Links.isPairingLink(url)) {
                    pairing = false;
                    settings.edit().putString(LAST_ORIGIN, origin).apply();
                    CookieManager.getInstance().flush();
                    view.clearHistory();
                    reload.setEnabled(true);
                    handler.post(() -> { if (view == web && !failed) showWorkspace(); });
                }
            }
        });
        dashboard.setVisibility(View.GONE);
        reload.setEnabled(!pairing);
        content.addView(web, new FrameLayout.LayoutParams(-1, -1));
        syncWebLifecycle();
        return true;
    }

    private void showWorkspace() {
        if (pairing || failed || activeOrigin == null || quickWeb != null) return;
        try (InputStream input = getAssets().open("workspace.html"); ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
            byte[] bytes = new byte[4096];
            for (int count; (count = input.read(bytes)) != -1;) buffer.write(bytes, 0, count);
            destroyPairingWeb();
            quickWeb = new WebView(this);
            WebSettings prefs = quickWeb.getSettings();
            prefs.setJavaScriptEnabled(true);
            prefs.setDomStorageEnabled(true);
            prefs.setUseWideViewPort(true);
            prefs.setAllowFileAccess(false);
            prefs.setAllowContentAccess(true); // Read user-selected content:// files; content navigation is blocked below.
            prefs.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
            CookieManager.getInstance().setAcceptThirdPartyCookies(quickWeb, false);
            quickWeb.setWebViewClient(new WebViewClient() {
                @Override public void onReceivedClientCertRequest(WebView view, ClientCertRequest request) {
                    PhoneKey.respond(request, activeOrigin);
                }
                @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                    return true;
                }
                @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                    return true;
                }
                @Override public void onPageFinished(WebView view, String url) {
                    if (view == quickWeb) syncWebLifecycle();
                }
            });
            quickWeb.setWebChromeClient(new WebChromeClient() {
                @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> result, FileChooserParams params) {
                    if (view != quickWeb || !workspace || outsideServer(view.getUrl()) || pendingFiles != null) {
                        result.onReceiveValue(null);
                        return true;
                    }
                    Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    picker.addCategory(Intent.CATEGORY_OPENABLE);
                    picker.setType("image/*");
                    picker.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/png", "image/jpeg", "image/webp", "image/gif"});
                    pendingFiles = result;
                    try {
                        startActivityForResult(picker, PICK_FILES);
                    } catch (ActivityNotFoundException e) {
                        completeFiles(null);
                        Toast.makeText(MainActivity.this, "Android file picker is unavailable.", Toast.LENGTH_LONG).show();
                    }
                    return true;
                }
            });
            content.addView(quickWeb, new FrameLayout.LayoutParams(-1, -1));
            workspace = true;
            dashboard.setVisibility(View.GONE);
            syncWebLifecycle();
            reload.setEnabled(true);
            quickWeb.loadDataWithBaseURL(activeOrigin + MOBILE_PATH, buffer.toString("UTF-8"), "text/html", "UTF-8", null);
        } catch (IOException | RuntimeException e) {
            showHome("The lightweight workspace could not open. Check Android System WebView and try again.");
        }
    }

    private boolean outsideServer(String url) {
        return activeOrigin == null || !activeOrigin.equals(Links.origin(url));
    }

    private void showWebError(WebView view) {
        showWebError(view, "Could not pair. Check that the metered stream is online, then try a new pairing code or link.");
    }

    private void showWebError(WebView view, String hint) {
        if (view != web || failed) return;
        failed = true;
        handler.post(() -> { if (view == web) showHome(hint); });
    }

    private void showHome(String hint) {
        destroyWeb();
        reload.setEnabled(false);
        String saved = settings.getString(LAST_ORIGIN, null);
        savedServer.setText(saved == null ? "" : "Saved server: " + saved);
        savedServer.setVisibility(saved == null ? View.GONE : View.VISIBLE);
        openSaved.setVisibility(saved == null ? View.GONE : View.VISIBLE);
        forget.setVisibility(saved == null ? View.GONE : View.VISIBLE);
        setMessage(hint);
        dashboard.setVisibility(View.VISIBLE);
    }

    private void forgetServer() {
        if (forgetting) return;
        forgetting = true;
        String saved = settings.getString(LAST_ORIGIN, null);
        if (saved != null) WebStorage.getInstance().deleteOrigin(saved);
        settings.edit().remove(LAST_ORIGIN).apply();
        showHome("Signing out...");
        CookieManager.getInstance().removeAllCookies(removed -> {
            CookieManager.getInstance().flush();
            forgetting = false;
            if (!isFinishing() && !isDestroyed()) setMessage("Server forgotten on this phone.");
        });
    }

    private void setMessage(String value) {
        message.setText(value == null ? "" : value);
        message.setVisibility(value == null ? View.GONE : View.VISIBLE);
    }

    private void destroyQuickWeb() {
        if (quickWeb != null) {
            WebView oldQuick = quickWeb;
            quickWeb = null;
            completeFiles(null);
            oldQuick.stopLoading();
            content.removeView(oldQuick);
            oldQuick.destroy();
        }
    }

    private void destroyWeb() {
        destroyQuickWeb();
        destroyPairingWeb();
        activeOrigin = null;
        workspace = false;
        pairing = false;
    }

    private void destroyPairingWeb() {
        if (web == null) return;
        WebView old = web;
        web = null;
        old.stopLoading();
        content.removeView(old);
        old.destroy();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == SCAN_PAIR) {
            if (result == RESULT_OK && data != null) {
                String url = data.getStringExtra(PairScannerActivity.PAIR_LINK);
                if (Links.isQrPairingLink(url)) {
                    linkInput.setText("");
                    open(url, Links.origin(url), true);
                } else if (Links.isEnrollmentLink(url)) {
                    linkInput.setText("");
                    promptEnrollment(url);
                }
            }
            return;
        }
        if (request != PICK_FILES || pendingFiles == null) return;
        Uri[] selected = WebChromeClient.FileChooserParams.parseResult(result, data);
        if (selected != null) {
            for (Uri uri : selected) {
                if (uri == null || !"content".equals(uri.getScheme())
                        || checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    selected = null;
                    break;
                }
            }
        }
        completeFiles(selected);
    }

    private void completeFiles(Uri[] uris) {
        ValueCallback<Uri[]> callback = pendingFiles;
        pendingFiles = null;
        if (callback != null) callback.onReceiveValue(uris);
    }

    private void updateUsage() {
        long rx = TrafficStats.getUidRxBytes(Process.myUid());
        long tx = TrafficStats.getUidTxBytes(Process.myUid());
        if (rx == lastRx && tx == lastTx) return;
        lastRx = rx;
        lastTx = tx;
        if (rx < 0 || tx < 0) {
            usage.setText("App data: unavailable on this device");
            return;
        }
        if (baseRx < 0 || rx < baseRx) baseRx = rx;
        if (baseTx < 0 || tx < baseTx) baseTx = tx;
        String label = "App data  ↓ " + bytes(rx - baseRx) + "   ↑ " + bytes(tx - baseTx);
        if (!TextUtils.equals(usage.getText(), label)) usage.setText(label);
    }

    private static String bytes(long value) {
        if (value >= 1_000_000_000L) return String.format(Locale.getDefault(), "%.1f GB", value / 1e9);
        if (value >= 1_000_000L) return String.format(Locale.getDefault(), "%.1f MB", value / 1e6);
        if (value >= 1000) return String.format(Locale.getDefault(), "%.1f KB", value / 1e3);
        return value + " B";
    }

    @Override protected void onStart() { super.onStart(); sample.run(); }
    @Override protected void onStop() { handler.removeCallbacks(sample); super.onStop(); }
    @Override protected void onDestroy() { destroyWeb(); super.onDestroy(); }

    @Override protected void onResume() { super.onResume(); resumed = true; syncWebLifecycle(); }
    @Override protected void onPause() { resumed = false; syncWebLifecycle(); super.onPause(); }

    private void syncWebLifecycle() {
        if (web != null) {
            if (resumed && !workspace) web.onResume();
            else web.onPause();
        }
        if (quickWeb != null) {
            if (resumed && workspace) quickWeb.onResume();
            else quickWeb.onPause();
            quickWeb.evaluateJavascript("window.setWorkspaceActive?.(" + (resumed && workspace) + ")", null);
        }
    }

    @Override public void onBackPressed() {
        if (workspace) {
            WebView current = quickWeb;
            current.evaluateJavascript("window.workspaceBack?.()", handled -> {
                if (current == quickWeb && !"true".equals(handled)) showHome(null);
            });
        }
        else if (web == null) super.onBackPressed();
        else showHome(null);
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private TextView text(String value, int size, boolean bold) {
        TextView result = new TextView(this);
        result.setText(value);
        result.setTextSize(size);
        result.setTextColor(INK);
        if (bold) result.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return result;
    }

    private Button button(String label, View.OnClickListener click) {
        Button result = new Button(this);
        result.setText(label);
        result.setAllCaps(false);
        result.setOnClickListener(click);
        return result;
    }

    private Button barButton(String label, View.OnClickListener click) {
        Button result = new Button(this, null, android.R.attr.borderlessButtonStyle);
        result.setText(label);
        result.setAllCaps(false);
        result.setTextColor(Color.WHITE);
        result.setMinWidth(dp(55));
        result.setOnClickListener(click);
        return result;
    }

    private void addSpaced(LinearLayout parent, View child, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        parent.addView(child, params);
    }
}
