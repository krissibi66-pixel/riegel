package com.google.android.apps.search.assistant.surfaces.voice.robin.ui.floaty.activity;

public class FloatyActivity extends android.app.Activity {
    @Override protected void onCreate(android.os.Bundle b) {
        super.onCreate(b);
        // Auch ein Menü im kleinen Fenster darf nicht sperren
        new android.os.Handler().postDelayed(() -> new android.app.AlertDialog.Builder(this).setMessage("Antwort").show(), 1200);
    }
}
