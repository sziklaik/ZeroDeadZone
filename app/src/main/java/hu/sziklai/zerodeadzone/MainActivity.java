package hu.sziklai.zerodeadzone;

import android.app.Activity;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(1);
        layout.setPadding(32, 32, 32, 32);

        TextView text = new TextView(this);
        text.setText(
                "ZeroDeadZone 1.0\n\n"
                + "Enable the module for target apps in LSPosed. Behavior is selected from runtime UI/gesture capabilities; target package names are not used as exceptions.\n\n"
                + "Android scroll containers use a direct pre-slop pixel prefix. Custom GestureDetector content gets an immediate pre-slop onScroll path with wheel fallback only when needed; horizontal pager/carousel owners keep native directional arbitration. Compose is handled through AndroidComposeView without private Compose-internal hooks. Chromium/WebView uses the early-scroll path. Debug TXT is written by each target application to Android/data/<package>/files/ZeroDeadZone-trace.txt; LSPosed log is not required."
        );
        layout.addView(text);
        setContentView(layout);
    }
}
