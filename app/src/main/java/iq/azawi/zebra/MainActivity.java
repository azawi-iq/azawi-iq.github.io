package iq.azawi.zebra;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.webkit.ConsoleMessage;
import android.webkit.SslErrorHandler;
import android.webkit.WebResourceResponse;
import android.net.http.SslError;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * AZAWI · الرئيسي — Zebra app.
 *
 * A full-screen window on the live site (azawi-iq.github.io). No Chrome and no
 * Google services needed: it uses the Android System WebView. Everything the
 * site does (sync, DataWedge scanning, camera, Excel files) works inside it, and
 * every site update reaches the app by itself.
 */
public class MainActivity extends Activity {

    private static final String START_URL = "https://azawi-iq.github.io/";
    private static final String HOST = "azawi-iq.github.io";
    private static final String SCAN_ACTION = "iq.azawi.zebra.SCAN";
    private static final int REQ_CAMERA = 1, REQ_FILE = 2, REQ_CAMERA_FOR_PHOTO = 3;

    private WebView web;
    private PermissionRequest pendingPermission;
    private ValueCallback<Uri[]> pendingFiles;
    private View splash;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Uri logUri;
    private Uri photoUri;              // where the camera writes a photo for <input type=file capture>
    private boolean photoOnly;
    private WebChromeClient.FileChooserParams pendingParams;

    /* Files the site makes in the browser (blob: links with a file name) are handed to the app,
       because a WebView cannot download blob: links by itself. Safe to run more than once. */
    private static final String SAVE_HOOK =
        "(function(){if(window.__azawiSave)return;window.__azawiSave=1;" +
        "var click=HTMLAnchorElement.prototype.click;" +
        "HTMLAnchorElement.prototype.click=function(){" +
        " var h=this.href||'',n=this.getAttribute('download');" +
        " if(n!=null&&h.indexOf('blob:')===0&&window.AzawiApp){" +
        "  fetch(h).then(function(r){return r.blob()}).then(function(b){" +
        "   var f=new FileReader();f.onload=function(){var d=String(f.result);" +
        "    AzawiApp.saveFile(n||'file',b.type||'application/octet-stream',d.substring(d.indexOf(',')+1));};" +
        "   f.readAsDataURL(b);});" +
        "  return;}" +
        " return click.apply(this,arguments);};})();" +
        /* A scan from DataWedge (sent to the app, not typed): fed to the page the way a
           keyboard scanner types it, so the page's own scan handling does the rest. */
        "window.__azawiScan=function(code){var a=document.activeElement;" +
        " var key=function(t,k){t.dispatchEvent(new KeyboardEvent('keydown',{key:k,bubbles:true,cancelable:true}));};" +
        " if(a&&a.matches&&a.matches('input[type=search],input[type=text],input:not([type]),textarea')){" +
        "  a.value=code;a.dispatchEvent(new Event('input',{bubbles:true}));key(a,'Enter');return;}" +
        " var t=(a&&a!==document.body)?a:document;for(var i=0;i<code.length;i++)key(t,code[i]);key(t,'Enter');};" +
        /* Back key: close what is open and stay on the same tab; with nothing open, leave the app. */
        "window.__azawiBack=function(){" +
        /* the page can decide itself (newer site versions): 'h' handled, 'x' leave */
        " try{if(typeof window.azawiOnBack==='function'){var r=window.azawiOnBack();if(r==='h'||r==='x')return r;}}catch(e){}" +
        " var on=function(id){var e=document.getElementById(id);return e&&e.classList.contains('on')?e:null;};" +
        /* الجرد runs in its own frame: close its photo / open item first, with its own back. */
        " try{var f=document.getElementById('jardFrame');if(f&&!f.hidden&&f.contentWindow){var w=f.contentWindow,d=w.document;" +
        "  var vw=d.querySelector('.vw');if(vw){vw.remove();return 'h';}" +
        "  var it=d.getElementById('d');if(it&&!it.hidden&&typeof w.closeItem==='function'){w.closeItem();return 'h';}" +
        "  if(!d.querySelector('#w .whos')&&typeof w.ask==='function'){w.ask();return 'h';}}}catch(e){}" +
        " var o=on('lightbox')||on('qtyOverlay')||on('doneOverlay');" +
        " if(o){o.dispatchEvent(new MouseEvent('click',{bubbles:true}));return 'h';}" +
        " return 'x';};";

    /** Scans from DataWedge arrive here (profile «AZAWI», intent output) and go to the page. */
    private final BroadcastReceiver scans = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String code = i.getStringExtra("com.symbol.datawedge.data_string");
            if (code == null) return;
            code = code.trim();
            log("scan " + code);
            String safe = code.replaceAll("[^0-9A-Za-z\\-_.]", "");
            if (!safe.isEmpty()) web.evaluateJavascript("window.__azawiScan&&window.__azawiScan('" + safe + "')", null);
        }
    };

    /**
     * Make a DataWedge profile for this app: the scanner on, keystrokes off, and every
     * scan sent to the app as a broadcast. Works whether or not a keyboard field is focused.
     */
    private void setUpDataWedge() {
        try {
            Bundle profile = new Bundle();
            profile.putString("PROFILE_NAME", "AZAWI");
            profile.putString("PROFILE_ENABLED", "true");
            profile.putString("CONFIG_MODE", "CREATE_IF_NOT_EXIST");

            Bundle app = new Bundle();
            app.putString("PACKAGE_NAME", getPackageName());
            app.putStringArray("ACTIVITY_LIST", new String[]{"*"});
            profile.putParcelableArray("APP_LIST", new Bundle[]{app});

            Bundle barcode = new Bundle();
            barcode.putString("PLUGIN_NAME", "BARCODE");
            barcode.putString("RESET_CONFIG", "true");
            Bundle bp = new Bundle();
            bp.putString("scanner_selection", "auto");
            bp.putString("scanner_input_enabled", "true");
            barcode.putBundle("PARAM_LIST", bp);

            Bundle intent = new Bundle();
            intent.putString("PLUGIN_NAME", "INTENT");
            intent.putString("RESET_CONFIG", "true");
            Bundle ip = new Bundle();
            ip.putString("intent_output_enabled", "true");
            ip.putString("intent_action", SCAN_ACTION);
            ip.putString("intent_delivery", "2");          // broadcast
            intent.putBundle("PARAM_LIST", ip);

            Bundle keys = new Bundle();
            keys.putString("PLUGIN_NAME", "KEYSTROKE");
            keys.putString("RESET_CONFIG", "true");
            Bundle kp = new Bundle();
            kp.putString("keystroke_output_enabled", "false");
            keys.putBundle("PARAM_LIST", kp);

            ArrayList<Bundle> plugins = new ArrayList<>();
            plugins.add(barcode); plugins.add(intent); plugins.add(keys);
            profile.putParcelableArrayList("PLUGIN_CONFIG", plugins);

            Intent i = new Intent("com.symbol.datawedge.api.ACTION");
            i.putExtra("com.symbol.datawedge.api.SET_CONFIG", profile);
            sendBroadcast(i);
            log("DataWedge profile sent");
        } catch (Exception e) { log("DataWedge setup failed: " + e); }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#15100D"));
        FrameLayout root = new FrameLayout(this);
        root.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        splash = makeSplash();
        root.addView(splash, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
        /* The scanner (DataWedge) types into whatever has keyboard focus: keep it on the page,
           so a scan works on سحب / إرجاع without tapping the search box first. */
        web.setFocusable(true);
        web.setFocusableInTouchMode(true);
        web.requestFocus(View.FOCUS_DOWN);
        startLog();
        setUpDataWedge();

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);           // device code, server copy and queue live in localStorage
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setUserAgentString(s.getUserAgentString() + " AzawiZebraApp/6.0");   // still "Android": the site opens the Zebra screen

        /* Older WebViews add "X-Requested-With: <app id>" to every request; the database
           server does not allow that header, so requests to it could fail. Send it nowhere. */
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(s, Collections.emptySet());
            log("X-Requested-With: off");
        } else log("X-Requested-With: cannot turn off on this WebView");

        web.addJavascriptInterface(new Bridge(), "AzawiApp");
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(web, SAVE_HOOK, Collections.singleton("https://" + HOST));
        }

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (HOST.equals(u.getHost())) return false;            // our site: stay inside the app
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception e) { /* no app for it */ }
                return true;
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                v.evaluateJavascript(SAVE_HOOK, null);                  // also when document-start scripts are not supported
                log("page finished: " + url);
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest req, WebResourceError err) {
                log("net error " + err.getErrorCode() + " " + err.getDescription() + " " + req.getMethod() + " " + req.getUrl());
                if (req.isForMainFrame()) { hideSplash(); showOffline(); }
            }

            @Override
            public void onReceivedHttpError(WebView v, WebResourceRequest req, WebResourceResponse res) {
                log("http " + res.getStatusCode() + " " + req.getMethod() + " " + req.getUrl());
            }

            @Override
            public void onReceivedSslError(WebView v, SslErrorHandler h, SslError e) {
                log("ssl error " + e.getPrimaryError() + " " + e.getUrl());
                h.cancel();
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage m) {
                if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR || m.messageLevel() == ConsoleMessage.MessageLevel.WARNING)
                    log("js " + m.messageLevel() + ": " + m.message() + " @" + m.lineNumber());
                return true;
            }

            @Override
            public void onPermissionRequest(PermissionRequest req) {
                runOnUiThread(() -> {
                    if (!HOST.equals(req.getOrigin().getHost())) { req.deny(); return; }
                    if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                        req.grant(req.getResources());
                    } else {
                        pendingPermission = req;
                        requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
                    }
                });
            }

            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (pendingFiles != null) pendingFiles.onReceiveValue(null);
                pendingFiles = cb;
                boolean image = false;
                for (String a : params.getAcceptTypes()) if (a != null && a.startsWith("image")) image = true;
                log("file chooser: image=" + image + " capture=" + params.isCaptureEnabled());
                if (image) {
                    photoOnly = params.isCaptureEnabled();       // capture="environment": straight to the camera
                    if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) openCamera(params);
                    else { pendingParams = params; requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA_FOR_PHOTO); }
                    return true;
                }
                try {
                    startActivityForResult(params.createIntent(), REQ_FILE);
                } catch (Exception e) {
                    pendingFiles = null;
                    return false;
                }
                return true;
            }
        });

        web.setDownloadListener((url, ua, disposition, mime, length) -> {
            if (url.startsWith("blob:")) return;                        // handled by SAVE_HOOK
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception e) { /* ignore */ }
        });

        try {
            android.content.pm.PackageInfo wv = WebViewCompat.getCurrentWebViewPackage(this);
            log("Android " + Build.VERSION.RELEASE + " · WebView " + (wv == null ? "?" : wv.packageName + " " + wv.versionName));
        } catch (Exception e) { log("WebView version unknown"); }

        if (state != null) web.restoreState(state);
        else web.loadUrl(START_URL);
        watchReady();
    }

    /** Camera for a photo field. With capture: camera only; otherwise camera or gallery. */
    private void openCamera(WebChromeClient.FileChooserParams params) {
        Intent cam = null;
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            try {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Images.Media.DISPLAY_NAME, "AZAWI_" + System.currentTimeMillis() + ".jpg");
                cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) cv.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/AZAWI");
                photoUri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
                cam = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
                cam.putExtra(MediaStore.EXTRA_OUTPUT, photoUri);
                cam.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception e) { log("camera uri failed: " + e); cam = null; photoUri = null; }
        }
        Intent go;
        if (cam != null && photoOnly) go = cam;
        else {
            go = Intent.createChooser(params.createIntent(), "اختار صورة");
            if (cam != null) go.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{cam});
        }
        try { startActivityForResult(go, REQ_FILE); }
        catch (Exception e) {
            log("no camera app: " + e);
            try { photoOnly = false; startActivityForResult(params.createIntent(), REQ_FILE); }
            catch (Exception e2) { if (pendingFiles != null) pendingFiles.onReceiveValue(null); pendingFiles = null; }
        }
    }

    /** Logo + «جاري التحميل…» while the big page loads, instead of a black screen. */
    private View makeSplash() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(Color.parseColor("#15100D"));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        int px = (int) (96 * getResources().getDisplayMetrics().density);
        box.addView(logo, new LinearLayout.LayoutParams(px, px));
        TextView t = new TextView(this);
        t.setText("AZAWI · الرئيسي\nجاري التحميل…");
        t.setTextColor(Color.parseColor("#F6EEE7"));
        t.setTextSize(18);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, px / 3, 0, 0);
        box.addView(t);
        return box;
    }

    /** Hide the splash once the Zebra screen is really drawn (its status pill exists). */
    private void watchReady() {
        ui.postDelayed(new Runnable() {
            int tries = 0;
            @Override public void run() {
                if (splash == null || splash.getVisibility() != View.VISIBLE) return;
                web.evaluateJavascript("!!document.getElementById('syncPill')", r -> {
                    if ("true".equals(r) || ++tries > 120) { hideSplash(); log("screen ready after ~" + (tries / 2) + " s"); }
                    else ui.postDelayed(this, 500);
                });
            }
        }, 500);
    }

    private void hideSplash() {
        if (splash != null) splash.setVisibility(View.GONE);
        web.requestFocus(View.FOCUS_DOWN);
    }

    /* ---------- a small log file (Download/AZAWI-log.txt) to find problems ---------- */

    private void startLog() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return;
        try {
            getContentResolver().delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                MediaStore.Downloads.DISPLAY_NAME + "=?", new String[]{"AZAWI-log.txt"});
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Downloads.DISPLAY_NAME, "AZAWI-log.txt");
            cv.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
            cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            logUri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
        } catch (Exception e) { logUri = null; }
        log("app 6 started");
    }

    private int logged = 0;
    private synchronized void log(String line) {
        if (logUri == null || logged > 400) return;               // keep it small
        logged++;
        String t = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        try (OutputStream out = getContentResolver().openOutputStream(logUri, "wa")) {
            out.write((t + "  " + line + "\n").getBytes("UTF-8"));
        } catch (Exception e) { /* logging must never break the app */ }
    }

    /** No network on the first load: a simple page with a retry button. */
    private void showOffline() {
        String html = "<html dir='rtl'><body style='background:#15100D;color:#f6eee7;font-family:sans-serif;" +
            "display:flex;flex-direction:column;align-items:center;justify-content:center;height:100vh;margin:0;text-align:center'>" +
            "<div style='font-size:22px;font-weight:800;margin-bottom:8px'>ماكو اتصال</div>" +
            "<div style='color:#a3968a;margin-bottom:24px'>تأكد من الواي فاي وارجع حاول</div>" +
            "<button onclick=\"location.href='" + START_URL + "'\" style='background:#F37221;color:#fff;border:0;" +
            "border-radius:14px;padding:16px 40px;font-size:18px;font-weight:800'>حاول مرة ثانية</button></body></html>";
        web.loadDataWithBaseURL(START_URL, html, "text/html", "utf-8", START_URL);
    }

    /** Called from the page (SAVE_HOOK): saves a file into Downloads. */
    private class Bridge {
        @JavascriptInterface
        public void saveFile(String name, String mime, String base64) {
            String safe = name.replaceAll("[\\\\/:*?\"<>|]", "_");
            try {
                byte[] data = Base64.decode(base64, Base64.DEFAULT);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.Downloads.DISPLAY_NAME, safe);
                    cv.put(MediaStore.Downloads.MIME_TYPE, mime);
                    cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                    Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                    if (uri == null) throw new Exception("no uri");
                    try (OutputStream out = getContentResolver().openOutputStream(uri)) { out.write(data); }
                } else {
                    File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                    try (OutputStream out = new FileOutputStream(new File(dir, safe))) { out.write(data); }
                }
                toast("⬇ انحفظ بالتنزيلات: " + safe);
            } catch (Exception e) {
                toast("ما انحفظ الملف");
            }
        }
    }

    private void toast(String msg) {
        runOnUiThread(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (code == REQ_CAMERA_FOR_PHOTO && pendingParams != null) {
            WebChromeClient.FileChooserParams p = pendingParams;
            pendingParams = null;
            openCamera(p);                         // without permission it falls back to the gallery
            return;
        }
        if (code == REQ_CAMERA && pendingPermission != null) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) pendingPermission.grant(pendingPermission.getResources());
            else pendingPermission.deny();
            pendingPermission = null;
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        if (code == REQ_FILE && pendingFiles != null) {
            Uri[] got = null;
            if (result == RESULT_OK) {
                boolean fromCamera = photoUri != null && (data == null || data.getData() == null);
                got = fromCamera ? new Uri[]{photoUri} : WebChromeClient.FileChooserParams.parseResult(result, data);
            }
            if ((got == null || got.length == 0 || got[0] != photoUri) && photoUri != null) {
                try { getContentResolver().delete(photoUri, null, null); } catch (Exception e) { /* empty photo slot */ }
            }
            log("photo result: " + result + " " + (got == null ? "none" : got.length + " file(s)"));
            pendingFiles.onReceiveValue(got);
            pendingFiles = null;
            photoUri = null;
            return;
        }
        super.onActivityResult(code, result, data);
    }

    @Override
    public void onBackPressed() {
        /* The page decides first: close an open sheet / item and stay on the same tab. */
        web.evaluateJavascript("window.__azawiBack?window.__azawiBack():'x'", r -> {
            if ("\"h\"".equals(r)) return;
            if (web.canGoBack()) web.goBack();
            else moveTaskToBack(true);          // keep the app (and anything still sending) alive
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override protected void onResume() {
        super.onResume();
        web.onResume();
        web.requestFocus(View.FOCUS_DOWN);
        IntentFilter f = new IntentFilter(SCAN_ACTION);
        f.addCategory(Intent.CATEGORY_DEFAULT);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(scans, f, Context.RECEIVER_EXPORTED);   // DataWedge is another app
        else registerReceiver(scans, f);
    }
    @Override protected void onPause() {
        try { unregisterReceiver(scans); } catch (Exception e) { /* not registered */ }
        web.onPause();
        super.onPause();
    }
}
