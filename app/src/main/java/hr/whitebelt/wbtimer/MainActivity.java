package hr.whitebelt.wbtimer;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.content.pm.ActivityInfo;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

public class MainActivity extends Activity {
    private WebView web;

    // Pause / Skip / Reset buttons in the notification come back here.
    private final BroadcastReceiver cmdReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            String cmd = i.getStringExtra("cmd");
            if (cmd == null || web == null) return;
            String js = JSONObject.quote(cmd);
            web.post(() -> web.evaluateJavascript("window.wbCmd&&window.wbCmd(" + js + ")", null));
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // The whole point of a mat timer: the screen never turns off while the app is open.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        web = new WebView(this);
        web.setBackgroundColor(0xFF000000);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(true);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if ("file".equals(u.getScheme())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) {}
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "WBNative");
        setContentView(web);
        if (savedInstanceState != null) web.restoreState(savedInstanceState);
        else web.loadUrl("file:///android_asset/index.html");

        IntentFilter f = new IntentFilter(TimerService.ACTION_CMD);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(cmdReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(cmdReceiver, f);

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    @Override
    protected void onDestroy() {
        try { unregisterReceiver(cmdReceiver); } catch (Exception ignored) {}
        stopService(new Intent(this, TimerService.class));
        super.onDestroy();
    }

    class Bridge {
        @JavascriptInterface
        public void landscape(final boolean on) {
            runOnUiThread(() -> {
                setRequestedOrientation(on
                        ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        : ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR);
                immersive(on);
            });
        }

        /** Called by the page whenever the timer state changes (start, pause, new round, reset). */
        @JavascriptInterface
        public void status(String json) {
            try {
                JSONObject o = new JSONObject(json);
                Context c = MainActivity.this;
                Intent svc = new Intent(c, TimerService.class);
                if (o.optBoolean("active")) {
                    Bundle b = new Bundle();
                    b.putString("title", o.optString("title"));
                    b.putString("text", o.optString("text"));
                    b.putString("color", o.optString("color", "#17a34a"));
                    b.putString("skip", o.optString("skip", ""));
                    b.putBoolean("running", o.optBoolean("running"));
                    b.putBoolean("down", o.optBoolean("down", true));
                    b.putLong("when", o.optLong("when", System.currentTimeMillis()));
                    b.putDouble("secs", o.optDouble("secs", 0));
                    if (TimerService.alive && TimerService.inst != null) {
                        TimerService.update(b);
                    } else {
                        svc.putExtras(b);
                        if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc); else startService(svc);
                    }
                } else {
                    stopService(svc);
                    if (o.optBoolean("done")) TimerService.finished(c, o.optString("title", "Done"), o.optString("text", ""));
                }
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public void immersive(final boolean on) {
            runOnUiThread(() -> MainActivity.this.immersive(on));
        }
    }

    @SuppressWarnings("deprecation")
    private void immersive(boolean on) {
        View d = getWindow().getDecorView();
        d.setSystemUiVisibility(on
                ? View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                  | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                  | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                : View.SYSTEM_UI_FLAG_VISIBLE);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        web.evaluateJavascript(
            "(window.wbBack?window.wbBack():0)",
            r -> { if (!"1".equals(r)) MainActivity.super.onBackPressed(); });
    }
}
