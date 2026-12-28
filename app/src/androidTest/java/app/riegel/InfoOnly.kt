package app.riegel

import android.app.Activity
import android.os.Bundle
import android.widget.TextView

class InfoOnly : Activity() {
    override fun onCreate(b: Bundle?) { super.onCreate(b); setContentView(TextView(this).apply { text = "Dienst" }) }
}
