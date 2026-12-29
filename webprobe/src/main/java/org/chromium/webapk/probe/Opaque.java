package org.chromium.webapk.probe;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;

/** Startet Chrome wie die Hülle einer installierten Web-App: im selben Task. */
public class Opaque extends Activity {
    private boolean started;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String url;
        try {
            url = getPackageManager().getApplicationInfo(getPackageName(), 128).metaData.getString("org.chromium.webapk.shell_apk.startUrl");
        } catch (Exception e) { throw new RuntimeException(e); }
        Intent i = new Intent("com.google.android.apps.chrome.webapps.WebappManager.ACTION_START_WEBAPP");
        i.setPackage("com.android.chrome");
        i.putExtra("org.chromium.chrome.browser.webapp_url", url);
        i.putExtra("org.chromium.chrome.browser.webapp_source", 9);
        i.putExtra("org.chromium.chrome.browser.webapk_package_name", getPackageName());
        i.putExtra("org.chromium.webapk.splash_provided_by_webapk", getIntent().getBooleanExtra("splash", true));
        new Handler().postDelayed(() -> { started = true; startActivityForResult(i, 0); }, 500);
    }

    @Override protected void onActivityResult(int r, int c, Intent d) { if (started) finish(); }
}
