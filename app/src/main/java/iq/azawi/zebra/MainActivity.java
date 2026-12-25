package iq.azawi.zebra;

import android.Manifest;
import android.app.Activity;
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
import android.view.View;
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

import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.Collections;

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
    private static final int REQ_CAMERA = 1, REQ_FILE = 2;

    private WebView web;
    private PermissionRequest pendingPermission;
    private ValueCallback<Uri[]> pendingFiles;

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
        " return click.apply(this,arguments);};})();";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#15100D"));
        web.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);           // device code, server copy and queue live in localStorage
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setUserAgentString(s.getUserAgentString() + " AzawiZebraApp/1.0");   // still "Android": the site opens the Zebra screen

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
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest req, WebResourceError err) {
                if (req.isForMainFrame()) showOffline();
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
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

        if (state != null) web.restoreState(state);
        else web.loadUrl(START_URL);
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
        if (code == REQ_CAMERA && pendingPermission != null) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) pendingPermission.grant(pendingPermission.getResources());
            else pendingPermission.deny();
            pendingPermission = null;
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        if (code == REQ_FILE && pendingFiles != null) {
            pendingFiles.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result, data));
            pendingFiles = null;
            return;
        }
        super.onActivityResult(code, result, data);
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else moveTaskToBack(true);              // keep the app (and anything still sending) alive
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override protected void onResume() { super.onResume(); web.onResume(); }
    @Override protected void onPause() { web.onPause(); super.onPause(); }
}
