package net.ryuya_dev.galaxydownmixervector;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.MenuItem;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.NestedScrollView;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.divider.MaterialDivider;
import com.google.android.material.textfield.TextInputEditText;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

public final class NoticesActivity extends AppCompatActivity {
    private MaterialToolbar toolbar;
    private NestedScrollView catalog;
    private NestedScrollView reader;
    private TextInputEditText search;
    private TextView body;
    private NoticeCatalog.Entry selected;
    private int[] offsets = new int[2];
    private int tab;
    private int catalogOffset;
    private final OnBackPressedCallback detailBack = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() { back(); }
    };

    @Override protected void onCreate(Bundle state) {
        if (AppTheme.isMaterialYouEnabled(this)) DynamicColors.applyToActivityIfAvailable(this);
        super.onCreate(state);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_licenses);
        configureWindow();
        toolbar = findViewById(R.id.license_toolbar);
        toolbar.setNavigationOnClickListener(view -> back());
        getOnBackPressedDispatcher().addCallback(this, detailBack);
        catalog = findViewById(R.id.license_catalog);
        reader = findViewById(R.id.license_reader);
        search = findViewById(R.id.license_search);
        body = findViewById(R.id.license_text);
        TextView summary = findViewById(R.id.license_summary);
        View field = findViewById(R.id.license_field);
        List<NoticeCatalog.Entry> entries;
        try {
            entries = NoticeCatalog.parse(read(NoticeCatalog.NOTICES), getString(R.string.app_name),
                    BuildConfig.VERSION_NAME, getString(R.string.license_component_notice));
        } catch (IOException error) {
            summary.setText(R.string.license_cannot_read);
            field.setVisibility(View.GONE);
            return;
        }
        summary.setText(getString(R.string.catalog_summary, entries.size()));
        field.setVisibility(entries.size() >= 4 ? View.VISIBLE : View.GONE);
        if (state != null) search.setText(state.getString("query", ""));
        filter(entries, search.getText().toString());
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { filter(entries, s.toString()); }
        });
        if (state != null) {
            catalogOffset = state.getInt("catalogOffset");
            restoreScroll(catalog, catalogOffset);
            for (var entry : entries) {
                if (entry.id().equals(state.getString("selected"))) open(entry, state);
            }
        }
    }

    private void configureWindow() {
        View frame = findViewById(R.id.license_frame);
        View column = findViewById(R.id.license_column);
        int surface = MaterialColors.getColor(frame, com.google.android.material.R.attr.colorSurface);
        boolean light = ColorUtils.calculateLuminance(surface) > 0.5;
        var controller = WindowCompat.getInsetsController(getWindow(), frame);
        controller.setAppearanceLightStatusBars(light);
        controller.setAppearanceLightNavigationBars(light);
        ViewCompat.setOnApplyWindowInsetsListener(frame, (view, insets) -> {
            var safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });
        frame.addOnLayoutChangeListener((view, left, top, right, bottom, l, t, r, b) -> {
            int available = right - left - view.getPaddingLeft() - view.getPaddingRight();
            int width = available > dp(704) ? dp(704) : -1;
            if (column.getLayoutParams().width != width) {
                column.getLayoutParams().width = width;
                column.requestLayout();
            }
        });
        ViewCompat.requestApplyInsets(frame);
    }

    private void filter(List<NoticeCatalog.Entry> entries, String query) {
        LinearLayout list = findViewById(R.id.license_list);
        list.removeAllViews();
        section(list, R.string.license_app_section, entries, query, true);
        section(list, R.string.license_libraries_section, entries, query, false);
        findViewById(R.id.license_empty).setVisibility(list.getChildCount() == 0 ? View.VISIBLE : View.GONE);
    }

    private void section(LinearLayout list, int heading, List<NoticeCatalog.Entry> entries,
                         String query, boolean project) {
        var group = getLayoutInflater().inflate(R.layout.license_section, list, false);
        ((TextView) group.findViewById(R.id.section_heading)).setText(heading);
        LinearLayout rows = group.findViewById(R.id.section_rows);
        for (var item : entries) {
            if (project != item.id().equals("project") || !item.matches(query)) continue;
            if (rows.getChildCount() > 0) {
                var divider = new MaterialDivider(this);
                divider.setDividerInsetStart(dp(16));
                divider.setDividerInsetEnd(dp(16));
                rows.addView(divider);
            }
            View row = getLayoutInflater().inflate(R.layout.license_row, rows, false);
            ((TextView) row.findViewById(R.id.entry_name)).setText(item.title());
            badge(row.findViewById(R.id.entry_badge), item.license(),
                    com.google.android.material.R.attr.colorSecondaryContainer);
            TextView version = row.findViewById(R.id.entry_version);
            if (item.version().isEmpty()) version.setVisibility(View.GONE);
            else version.setText(item.version());
            row.setOnClickListener(view -> open(item, null));
            rows.addView(row);
        }
        if (rows.getChildCount() > 0) list.addView(group);
    }

    private void badge(TextView label, String value, int color) {
        var pill = new GradientDrawable();
        pill.setCornerRadius(dp(999));
        pill.setColor(MaterialColors.getColor(label, color));
        label.setBackground(pill);
        label.setText(value);
    }

    private void open(NoticeCatalog.Entry item, Bundle state) {
        if (state == null) catalogOffset = catalog.getScrollY();
        selected = item;
        detailBack.setEnabled(true);
        search.clearFocus();
        WindowCompat.getInsetsController(getWindow(), search).hide(WindowInsetsCompat.Type.ime());
        catalog.setVisibility(View.GONE);
        reader.setVisibility(View.VISIBLE);
        toolbar.setTitle(item.title());
        MenuItem copy = toolbar.getMenu().add(R.string.license_copy_action);
        copy.setIcon(R.drawable.ic_license_copy);
        copy.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        copy.setOnMenuItemClickListener(action -> {
            var clipboard = getSystemService(ClipboardManager.class);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText(item.title(), body.getText().toString()));
                Toast.makeText(this, R.string.license_copied, Toast.LENGTH_SHORT).show();
            }
            return true;
        });
        ((TextView) findViewById(R.id.reader_title)).setText(item.title());
        badge(findViewById(R.id.reader_badge), item.license(),
                com.google.android.material.R.attr.colorPrimaryContainer);
        String id = item.id().equals("project") ? getPackageName() : item.id();
        String meta = item.version().isEmpty() ? id : item.version() + " · " + id;
        if (id.equals("reference") || id.equals("io.github.libxposed:api")) {
            meta += "\n" + getString(R.string.legal_reference_only);
        }
        ((TextView) findViewById(R.id.reader_meta)).setText(meta);
        offsets = state == null ? new int[2] : state.getIntArray("offsets");
        tab = state == null ? 0 : state.getInt("tab");
        MaterialButtonToggleGroup tabs = findViewById(R.id.reader_tabs);
        tabs.clearOnButtonCheckedListeners();
        tabs.setVisibility(item.notice().isEmpty() || item.asset().isEmpty() ? View.GONE : View.VISIBLE);
        tabs.check(tab == 0 ? R.id.reader_license : R.id.reader_notice);
        tabs.addOnButtonCheckedListener((group, idChecked, checked) -> {
            if (!checked) return;
            offsets[tab] = reader.getScrollY();
            tab = idChecked == R.id.reader_notice ? 1 : 0;
            display(item, copy);
        });
        display(item, copy);
    }

    private void display(NoticeCatalog.Entry item, MenuItem copy) {
        try {
            body.setText(tab == 1 || item.asset().isEmpty() ? item.notice() : read(item.asset()));
            copy.setEnabled(true);
        } catch (IOException error) {
            body.setText(R.string.license_cannot_read);
            copy.setEnabled(false);
        }
        restoreScroll(reader, offsets[tab]);
    }

    private void restoreScroll(View view, int offset) {
        view.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                                 int oldLeft, int oldTop, int oldRight, int oldBottom) {
                v.removeOnLayoutChangeListener(this);
                v.scrollTo(0, offset);
            }
        });
        view.requestLayout();
    }

    private void back() {
        if (selected == null) {
            finish();
            return;
        }
        selected = null;
        detailBack.setEnabled(false);
        toolbar.getMenu().clear();
        toolbar.setTitle(R.string.licenses);
        reader.setVisibility(View.GONE);
        catalog.setVisibility(View.VISIBLE);
        restoreScroll(catalog, catalogOffset);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putString("query", search.getText().toString());
        out.putInt("catalogOffset", selected == null ? catalog.getScrollY() : catalogOffset);
        if (selected != null) {
            offsets[tab] = reader.getScrollY();
            out.putString("selected", selected.id());
            out.putIntArray("offsets", offsets);
            out.putInt("tab", tab);
        }
        super.onSaveInstanceState(out);
    }

    private String read(String path) throws IOException {
        try (var stream = getAssets().open(path); var buffer = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[8192];
            for (int count; (count = stream.read(chunk)) != -1; ) buffer.write(chunk, 0, count);
            return buffer.toString(StandardCharsets.UTF_8.name());
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
