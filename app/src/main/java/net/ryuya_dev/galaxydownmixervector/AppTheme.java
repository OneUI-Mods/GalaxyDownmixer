package net.ryuya_dev.galaxydownmixervector;

import android.app.Activity;
import android.content.Context;
import android.widget.TextView;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.materialswitch.MaterialSwitch;

final class AppTheme {
    private AppTheme() {}

    static boolean isMaterialYouSupported() {
        return DynamicColors.isDynamicColorAvailable();
    }

    static boolean isMaterialYouEnabled(Context context) {
        return isMaterialYouSupported()
                && context.getSharedPreferences("app_ui", Context.MODE_PRIVATE).getBoolean("dynamic", true);
    }

    static void setMaterialYouEnabled(Context context, boolean enabled) {
        context.getSharedPreferences("app_ui", Context.MODE_PRIVATE).edit().putBoolean("dynamic", enabled).apply();
    }

    static void bind(Activity activity) {
        MaterialSwitch toggle = activity.findViewById(R.id.material_you_switch);
        // 再作成時に古いビューの状態で保存済みのテーマを上書きしない。
        toggle.setSaveEnabled(false);
        toggle.setEnabled(isMaterialYouSupported());
        toggle.setChecked(isMaterialYouEnabled(activity));
        if (!toggle.isEnabled()) {
            TextView description = activity.findViewById(R.id.material_you_description);
            description.setText(R.string.material_you_unavailable);
        }
        toggle.setOnCheckedChangeListener((button, enabled) -> {
            if (enabled == isMaterialYouEnabled(activity)) return;
            setMaterialYouEnabled(activity, enabled);
            activity.recreate();
        });
    }
}
