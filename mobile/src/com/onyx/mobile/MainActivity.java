package com.onyx.mobile;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.util.Log;
import android.view.View;
import android.view.Window;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * ONYX Mobile — a self-contained mod library for Android.
 *
 * The web UI lives in assets/www. Native methods below provide the pieces a
 * WebView cannot do safely or reliably on its own: Modrinth API access without
 * CORS, streaming downloads with progress, jar validation, per-profile storage,
 * and exporting jars to the public Downloads folder for PojavLauncher.
 */
public class MainActivity extends Activity {
    private static final String TAG = "OnyxMobile";
    private static final String API_BASE = "https://api.modrinth.com";
    private static final String UA = "onyx-mobile/2.0.1 (ONYX Launcher)";
    private static final int FILE_PICK = 7001;
    private static final long MAX_JAR = 160L * 1024L * 1024L;
    private static final int MAX_STORE = 4 * 1024 * 1024;

    private WebView web;
    private ValueCallback<Uri[]> fileCallback;
    private final ExecutorService pool = Executors.newFixedThreadPool(3);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#f7f1e6"));
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setTextZoom(100);
        s.setSupportZoom(false);

        web.addJavascriptInterface(new Bridge(), "OnyxNative");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String scheme = uri.getScheme() == null ? "" : uri.getScheme();
                if (scheme.equals("file") || scheme.equals("about")) {
                    return false;
                }
                openExternal(uri);
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (fileCallback != null) {
                    fileCallback.onReceiveValue(null);
                }
                fileCallback = callback;
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                        "application/java-archive",
                        "application/zip",
                        "application/octet-stream"
                });
                try {
                    startActivityForResult(intent, FILE_PICK);
                    return true;
                } catch (Exception first) {
                    try {
                        Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
                        fallback.addCategory(Intent.CATEGORY_OPENABLE);
                        fallback.setType("*/*");
                        startActivityForResult(fallback, FILE_PICK);
                        return true;
                    } catch (Exception second) {
                        fileCallback = null;
                        toastUi(getString(R.string.picker_missing));
                        return false;
                    }
                }
            }

            @Override
            public void onConsoleMessage(android.webkit.ConsoleMessage message) {
                Log.d(TAG, message.message() + " @" + message.lineNumber());
            }
        });

        setContentView(web);
        applySystemBars(isSystemDark());
        web.loadUrl("file:///android_asset/www/index.html");

        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    this::handleBack
            );
        }
    }

    private void handleBack() {
        if (web != null && web.canGoBack()) {
            web.goBack();
        } else {
            finish();
        }
    }

    @Override
    public void onBackPressed() {
        handleBack();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FILE_PICK) {
            Uri[] result = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                result = new Uri[]{data.getData()};
            }
            if (fileCallback != null) {
                fileCallback.onReceiveValue(result);
                fileCallback = null;
            }
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    protected void onPause() {
        if (web != null) web.onPause();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
    }

    @Override
    protected void onDestroy() {
        pool.shutdownNow();
        if (web != null) {
            web.removeJavascriptInterface("OnyxNative");
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    private boolean isSystemDark() {
        int mode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    private void applySystemBars(boolean dark) {
        Window window = getWindow();
        int color = Color.parseColor(dark ? "#12100c" : "#f7f1e6");
        window.setStatusBarColor(color);
        window.setNavigationBarColor(color);
        View decor = window.getDecorView();
        int flags = decor.getSystemUiVisibility();
        if (dark) {
            flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        } else {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        decor.setSystemUiVisibility(flags);
        if (web != null) web.setBackgroundColor(color);
    }

    private void openExternal(Uri uri) {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme();
        if (!scheme.equals("https") && !scheme.equals("http")) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (Exception e) {
            toastUi(getString(R.string.no_browser));
        }
    }

    private void toastUi(String message) {
        runOnUiThread(() -> Toast.makeText(this, message, Toast.LENGTH_SHORT).show());
    }

    private void runJs(String js) {
        runOnUiThread(() -> {
            if (web != null) web.evaluateJavascript(js, null);
        });
    }

    private static String jsString(String value) {
        return JSONObject.quote(value == null ? "" : value);
    }

    private static String errorJson(String message) {
        try {
            return new JSONObject().put("__error", message == null ? "error" : message).toString();
        } catch (Exception e) {
            return "{\"__error\":\"error\"}";
        }
    }

    private File profilesRoot() {
        File base = getExternalFilesDir(null);
        if (base == null) base = getFilesDir();
        File root = new File(base, "profiles");
        if (!root.exists()) root.mkdirs();
        return root;
    }

    private File modsDir(String profileId) {
        String safe = profileId == null ? "" : profileId.replaceAll("[^a-zA-Z0-9_-]", "");
        if (safe.isEmpty()) safe = "default";
        File dir = new File(new File(profilesRoot(), safe), "mods");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private static String safeJarName(String raw) {
        String name = raw == null ? "" : raw.trim();
        if (name.isEmpty()) name = "mod.jar";
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
        name = name.replaceAll("\\s+", " ").trim();
        if (name.length() > 120) {
            String lower = name.toLowerCase();
            if (lower.endsWith(".jar")) {
                name = name.substring(0, 112) + ".jar";
            } else {
                name = name.substring(0, 120);
            }
        }
        if (!name.toLowerCase().endsWith(".jar")) name += ".jar";
        return name;
    }

    private static String baseJarName(String raw) {
        String name = safeJarName(raw);
        if (name.toLowerCase().endsWith(".disabled")) {
            name = name.substring(0, name.length() - 9);
        }
        return name;
    }

    private static boolean validJar(File file) {
        if (file == null || !file.isFile() || file.length() <= 0) return false;
        try (ZipFile zip = new ZipFile(file)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            boolean hasClass = false;
            boolean hasMeta = false;
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (name.endsWith(".class")) hasClass = true;
                if (name.equals("fabric.mod.json")
                        || name.equals("quilt.mod.json")
                        || name.equals("onyx.mod.json")
                        || name.equals("mcmod.info")
                        || name.equals("META-INF/mods.toml")
                        || name.equals("META-INF/neoforge.mods.toml")) {
                    hasMeta = true;
                }
            }
            return hasClass || hasMeta;
        } catch (Exception e) {
            return false;
        }
    }

    private static String readAll(InputStream in, int max) throws IOException {
        if (in == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        int total = 0;
        while ((count = in.read(buffer)) > 0) {
            total += count;
            if (total > max) throw new IOException("response too large");
            out.write(buffer, 0, count);
        }
        return out.toString(StandardCharsets.UTF_8.name());
    }

    private static long copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[65536];
        long total = 0;
        int count;
        while ((count = in.read(buffer)) > 0) {
            out.write(buffer, 0, count);
            total += count;
        }
        return total;
    }

    private String listModsJson(String profileId) {
        try {
            JSONArray array = new JSONArray();
            File[] files = modsDir(profileId).listFiles();
            if (files != null) {
                for (File file : files) {
                    if (!file.isFile()) continue;
                    String name = file.getName();
                    boolean enabled = !name.toLowerCase().endsWith(".disabled");
                    String base = enabled ? name : name.substring(0, name.length() - 9);
                    if (!base.toLowerCase().endsWith(".jar")) continue;
                    JSONObject item = new JSONObject();
                    item.put("fileName", name);
                    item.put("baseName", base);
                    item.put("size", file.length());
                    item.put("modified", file.lastModified());
                    item.put("enabled", enabled);
                    array.put(item);
                }
            }
            return array.toString();
        } catch (Exception e) {
            return "[]";
        }
    }

    public class Bridge {
        @JavascriptInterface
        public String getStore() {
            SharedPreferences prefs = getSharedPreferences("onyx_mobile", MODE_PRIVATE);
            return prefs.getString("state", "");
        }

        @JavascriptInterface
        public boolean setStore(String json) {
            if (json == null) return false;
            if (json.length() > MAX_STORE) return false;
            SharedPreferences prefs = getSharedPreferences("onyx_mobile", MODE_PRIVATE);
            return prefs.edit().putString("state", json).commit();
        }

        @JavascriptInterface
        public String getInfo() {
            try {
                String version = "2.0.1";
                try {
                    version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
                } catch (Exception ignored) {
                }
                JSONObject out = new JSONObject();
                out.put("version", version);
                out.put("package", getPackageName());
                out.put("android", Build.VERSION.RELEASE);
                out.put("device", Build.MANUFACTURER + " " + Build.MODEL);
                out.put("modsRoot", profilesRoot().getAbsolutePath());
                out.put("native", true);
                return out.toString();
            } catch (Exception e) {
                return errorJson(e.getMessage());
            }
        }

        @JavascriptInterface
        public String apiGet(String path) {
            if (path == null || !path.startsWith("/v2/")) {
                return errorJson("invalid API path");
            }
            HttpURLConnection conn = null;
            try {
                URL url = new URL(API_BASE + path);
                conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(30000);
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("User-Agent", UA);
                conn.setRequestProperty("Accept", "application/json");
                int code = conn.getResponseCode();
                String body = readAll(
                        code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream(),
                        6 * 1024 * 1024
                );
                if (code < 200 || code >= 300) {
                    return errorJson("Modrinth HTTP " + code + (body.isEmpty() ? "" : ": " + body.substring(0, Math.min(240, body.length()))));
                }
                return body;
            } catch (Exception e) {
                return errorJson(e.getMessage() == null ? "network error" : e.getMessage());
            } finally {
                if (conn != null) conn.disconnect();
            }
        }

        @JavascriptInterface
        public String listMods(String profileId) {
            return listModsJson(profileId);
        }

        @JavascriptInterface
        public String toggleMod(String profileId, String fileName, boolean enabled) {
            try {
                File dir = modsDir(profileId);
                String base = baseJarName(fileName);
                File active = new File(dir, base);
                File disabled = new File(dir, base + ".disabled");
                if (enabled) {
                    if (!active.exists() && disabled.exists()) {
                        if (!disabled.renameTo(active)) throw new IOException("rename failed");
                    }
                } else {
                    if (active.exists()) {
                        if (disabled.exists()) disabled.delete();
                        if (!active.renameTo(disabled)) throw new IOException("rename failed");
                    }
                }
                return listModsJson(profileId);
            } catch (Exception e) {
                return errorJson(e.getMessage());
            }
        }

        @JavascriptInterface
        public String deleteMod(String profileId, String fileName) {
            try {
                File dir = modsDir(profileId);
                String base = baseJarName(fileName);
                File active = new File(dir, base);
                File disabled = new File(dir, base + ".disabled");
                if (active.exists()) active.delete();
                if (disabled.exists()) disabled.delete();
                return listModsJson(profileId);
            } catch (Exception e) {
                return errorJson(e.getMessage());
            }
        }

        @JavascriptInterface
        public String saveModBase64(String profileId, String fileName, String base64) {
            File part = null;
            try {
                if (base64 == null || base64.isEmpty()) throw new IOException("empty file");
                String payload = base64;
                int comma = payload.indexOf(',');
                if (payload.startsWith("data:") && comma > 0) {
                    payload = payload.substring(comma + 1);
                }
                byte[] data = Base64.decode(payload, Base64.DEFAULT);
                if (data.length <= 0) throw new IOException("empty file");
                if (data.length > MAX_JAR) throw new IOException("file is larger than 160 MB");
                File dir = modsDir(profileId);
                String name = safeJarName(fileName);
                part = new File(dir, "." + name + ".import");
                try (FileOutputStream out = new FileOutputStream(part)) {
                    out.write(data);
                }
                if (!validJar(part)) throw new IOException("not a valid mod jar");
                File dest = new File(dir, name);
                if (dest.exists()) dest.delete();
                if (!part.renameTo(dest)) {
                    try (InputStream in = new FileInputStream(part);
                         OutputStream out = new FileOutputStream(dest)) {
                        copy(in, out);
                    }
                    part.delete();
                }
                return new JSONObject()
                        .put("ok", true)
                        .put("fileName", name)
                        .put("size", data.length)
                        .toString();
            } catch (Exception e) {
                if (part != null) part.delete();
                return errorJson(e.getMessage());
            }
        }

        @JavascriptInterface
        public void downloadMod(String url, String fileName, String profileId, String requestId) {
            pool.execute(() -> {
                File part = null;
                HttpURLConnection conn = null;
                try {
                    if (url == null || !url.startsWith("https://")) {
                        throw new IOException("HTTPS only");
                    }
                    String name = safeJarName(fileName);
                    File dir = modsDir(profileId);
                    File dest = new File(dir, name);
                    part = new File(dir, "." + name + ".part");

                    conn = (HttpURLConnection) new URL(url).openConnection();
                    conn.setConnectTimeout(20000);
                    conn.setReadTimeout(45000);
                    conn.setInstanceFollowRedirects(true);
                    conn.setRequestProperty("User-Agent", UA);
                    int code = conn.getResponseCode();
                    if (code < 200 || code >= 300) {
                        throw new IOException("download HTTP " + code);
                    }
                    long total = conn.getContentLengthLong();
                    long done = 0;
                    int lastPercent = -10;
                    try (InputStream in = new BufferedInputStream(conn.getInputStream());
                         OutputStream out = new FileOutputStream(part)) {
                        byte[] buffer = new byte[65536];
                        int count;
                        while ((count = in.read(buffer)) > 0) {
                            out.write(buffer, 0, count);
                            done += count;
                            if (done > MAX_JAR) throw new IOException("file is larger than 160 MB");
                            if (total > 0) {
                                int percent = (int) Math.min(100, (done * 100) / total);
                                if (percent >= lastPercent + 5) {
                                    lastPercent = percent;
                                    runJs("window.onyxDownloadProgress(" + jsString(requestId) + "," + percent + ")");
                                }
                            }
                        }
                    }
                    if (done <= 0) throw new IOException("empty download");
                    if (!validJar(part)) throw new IOException("downloaded file is not a valid mod jar");
                    if (dest.exists()) dest.delete();
                    if (!part.renameTo(dest)) {
                        try (InputStream in = new FileInputStream(part);
                             OutputStream out = new FileOutputStream(dest)) {
                            copy(in, out);
                        }
                        part.delete();
                    }
                    runJs("window.onyxDownloadDone(" + jsString(requestId) + ",true,"
                            + jsString(name) + "," + done + ")");
                } catch (Exception e) {
                    if (part != null) part.delete();
                    runJs("window.onyxDownloadDone(" + jsString(requestId) + ",false,"
                            + jsString(e.getMessage() == null ? "download failed" : e.getMessage()) + ",0)");
                } finally {
                    if (conn != null) conn.disconnect();
                }
            });
        }

        @JavascriptInterface
        public String exportMod(String profileId, String fileName) {
            File dest = null;
            Uri uri = null;
            try {
                File dir = modsDir(profileId);
                String base = baseJarName(fileName);
                File source = new File(dir, base);
                if (!source.exists()) {
                    File disabled = new File(dir, base + ".disabled");
                    if (disabled.exists()) source = disabled;
                }
                if (!source.exists()) throw new IOException("mod not found");

                ContentValues values = new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, source.getName());
                values.put(MediaStore.MediaColumns.MIME_TYPE, "application/java-archive");
                values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/ONYX Mods");
                values.put(MediaStore.MediaColumns.IS_PENDING, 1);
                uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                if (uri == null) throw new IOException("could not create download");
                try (InputStream in = new FileInputStream(source);
                     OutputStream out = getContentResolver().openOutputStream(uri)) {
                    if (out == null) throw new IOException("could not open download");
                    copy(in, out);
                }
                ContentValues doneValues = new ContentValues();
                doneValues.put(MediaStore.MediaColumns.IS_PENDING, 0);
                getContentResolver().update(uri, doneValues, null, null);
                return new JSONObject()
                        .put("ok", true)
                        .put("path", "Downloads/ONYX Mods/" + source.getName())
                        .toString();
            } catch (Exception e) {
                if (uri != null) {
                    try {
                        getContentResolver().delete(uri, null, null);
                    } catch (Exception ignored) {
                    }
                }
                return errorJson(e.getMessage());
            }
        }

        @JavascriptInterface
        public void setSystemTheme(boolean dark) {
            runOnUiThread(() -> applySystemBars(dark));
        }

        @JavascriptInterface
        public void toast(String message) {
            toastUi(message);
        }

        @JavascriptInterface
        public void openUrl(String url) {
            if (url == null) return;
            try {
                openExternal(Uri.parse(url));
            } catch (Exception e) {
                toastUi(getString(R.string.no_browser));
            }
        }
    }
}
