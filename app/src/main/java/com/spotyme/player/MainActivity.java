package com.spotyme.player;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

public class MainActivity extends Activity {
    private WebView webView;
    private ValueCallback<Uri[]> fileCallback;
    private static final int PICK_AUDIO = 41;
    private static final int REQUEST_OVERLAY = 42;
    private boolean webPageReady = false;
    private final java.util.ArrayDeque<String> pendingMediaCommands = new java.util.ArrayDeque<>();

    private final BroadcastReceiver mediaReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String command = intent.getStringExtra("command");
            if (command != null) {
                long seekPosition = intent.getLongExtra("position", 0);
                runOnUiThread(() -> dispatchMediaCommand(command, seekPosition));
            }
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 43);
        }
        getWindow().setStatusBarColor(0xFF080B10);
        getWindow().setNavigationBarColor(0xFF080B10);
        webView = new WebView(this);
        setContentView(webView);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setSupportZoom(false);
        webView.addJavascriptInterface(new SpotymeBridge(), "SpotymeAndroid");
        webView.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                webPageReady = true;
                while (!pendingMediaCommands.isEmpty()) {
                    String queued = pendingMediaCommands.removeFirst();
                    int split = queued.indexOf(':');
                    String command = split < 0 ? queued : queued.substring(0, split);
                    long position = 0;
                    try { position = split < 0 ? 0 : Long.parseLong(queued.substring(split + 1)); }
                    catch (NumberFormatException ignored) {}
                    dispatchMediaCommand(command, position);
                }
            }
        });
        webView.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(
                    WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("audio/*");
                intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                try {
                    startActivityForResult(intent, PICK_AUDIO);
                } catch (android.content.ActivityNotFoundException error) {
                    fileCallback = null;
                    callback.onReceiveValue(null);
                    Toast.makeText(MainActivity.this, "No file picker is available on this device", Toast.LENGTH_LONG).show();
                }
                return true;
            }
        });
        IntentFilter filter = new IntentFilter(SpotymeMediaService.ACTION_MEDIA_CONTROL);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(mediaReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(mediaReceiver, filter);
        webView.loadUrl("file:///android_asset/index.html");
    }

    private void dispatchMediaCommand(String command, long position) {
        if (webView == null) return;
        if (!webPageReady) {
            pendingMediaCommands.addLast(command + ":" + position);
            return;
        }
        webView.post(() -> webView.evaluateJavascript(
                "window.spotymeNativeCommand && window.spotymeNativeCommand('" + command + "'," + position + ")", null));
    }

    private class SpotymeBridge {
        @JavascriptInterface public void updatePlayer(String title, String artist, boolean playing, long duration, long position, boolean favorite) {
            Intent i = new Intent(MainActivity.this, SpotymeMediaService.class);
            i.setAction(SpotymeMediaService.ACTION_UPDATE);
            i.putExtra("title", title);
            i.putExtra("artist", artist);
            i.putExtra("playing", playing);
            i.putExtra("duration", duration);
            i.putExtra("position", position);
            i.putExtra("favorite", favorite);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
        }

        @JavascriptInterface public void showFloating() {
            runOnUiThread(() -> {
                if (!Settings.canDrawOverlays(MainActivity.this)) {
                    Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + getPackageName()));
                    startActivityForResult(i, REQUEST_OVERLAY);
                    Toast.makeText(MainActivity.this, "Allow spotyme to display over other apps", Toast.LENGTH_LONG).show();
                } else {
                    Intent i = new Intent(MainActivity.this, SpotymeMediaService.class);
                    i.setAction(SpotymeMediaService.ACTION_SHOW_OVERLAY);
                    startService(i);
                }
            });
        }

        @JavascriptInterface public void hideFloating() {
            Intent i = new Intent(MainActivity.this, SpotymeMediaService.class);
            i.setAction(SpotymeMediaService.ACTION_HIDE_OVERLAY);
            startService(i);
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_OVERLAY) {
            if (Build.VERSION.SDK_INT >= 23 && Settings.canDrawOverlays(this)) {
                Intent i = new Intent(this, SpotymeMediaService.class);
                i.setAction(SpotymeMediaService.ACTION_SHOW_OVERLAY);
                startService(i);
            }
        }
        if (requestCode == PICK_AUDIO && fileCallback != null) {
            Uri[] results = null;
            if (resultCode == Activity.RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    int count = data.getClipData().getItemCount();
                    results = new Uri[count];
                    for (int i = 0; i < count; i++) results[i] = data.getClipData().getItemAt(i).getUri();
                } else if (data.getData() != null) results = new Uri[]{data.getData()};
            }
            fileCallback.onReceiveValue(results);
            fileCallback = null;
        }
    }

    @Override public void onBackPressed() {
        if (webView != null && webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        if (fileCallback != null) { fileCallback.onReceiveValue(null); fileCallback = null; }
        try { unregisterReceiver(mediaReceiver); } catch (Exception ignored) {}
        if (webView != null) { webView.stopLoading(); webView.destroy(); webView = null; }
        super.onDestroy();
    }
}