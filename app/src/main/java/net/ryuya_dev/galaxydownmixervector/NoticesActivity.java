package net.ryuya_dev.galaxydownmixervector;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.textview.MaterialTextView;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

public final class NoticesActivity extends AppCompatActivity {
    @Override protected void onCreate(Bundle state) {
        DynamicColors.applyToActivityIfAvailable(this);
        super.onCreate(state);
        EdgeToEdge.enable(this);
        var frame = new FrameLayout(this);
        var column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        frame.addView(column, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER_HORIZONTAL));
        frame.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int available = right - left - view.getPaddingLeft() - view.getPaddingRight();
            int width = available > dp(704) ? dp(704) : -1;
            if (column.getLayoutParams().width != width) {
                column.getLayoutParams().width = width;
                column.requestLayout();
            }
        });
        ViewCompat.setOnApplyWindowInsetsListener(frame, (view, insets) -> {
            var safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });
        var bar = new MaterialToolbar(this);
        bar.setTitle(R.string.licenses);
        bar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material);
        bar.setNavigationContentDescription(R.string.license_back_action);
        bar.setNavigationOnClickListener(view -> finish());
        column.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        var body = new MaterialTextView(this);
        body.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge);
        body.setTextIsSelectable(true);
        body.setPaddingRelative(dp(24), dp(20), dp(24), dp(32));
        var scroll = new ScrollView(this);
        scroll.setId(R.id.notices_scroll);
        scroll.addView(body);
        column.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(frame);
        ViewCompat.requestApplyInsets(frame);
        try (var stream = getAssets().open("THIRD_PARTY_NOTICES.txt")) {
            var buffer = new java.io.ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            for (int count; (count = stream.read(chunk)) != -1; ) buffer.write(chunk, 0, count);
            String notices = buffer.toString(StandardCharsets.UTF_8.name());
            body.setText(notices);
            bar.getMenu().add(R.string.license_copy_action).setOnMenuItemClickListener(item -> {
                var clipboard = getSystemService(ClipboardManager.class);
                if (clipboard != null) clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.licenses), notices));
                return true;
            }).setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_IF_ROOM);
        } catch (IOException error) {
            body.setText(R.string.license_cannot_read);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
