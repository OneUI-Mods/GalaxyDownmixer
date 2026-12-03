package net.ryuya_dev.galaxydownmixervector;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import com.google.android.material.color.MaterialColors;
import java.util.Arrays;

public final class MeterView extends View {
    static final String[] LABELS = {"FL", "FR", "C", "LFE", "BL", "BR", "SL", "SR", "TFL", "TFR", "TBL", "TBR", "L", "R"};
    final float[] peak = new float[MatrixMeter.CHANNELS];
    final float[] rms = new float[MatrixMeter.CHANNELS];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private final int primary, surface, text;

    public MeterView(Context context, AttributeSet attributes) {
        super(context, attributes);
        dp = getResources().getDisplayMetrics().density;
        primary = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary);
        surface = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceVariant);
        text = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 10,
                getResources().getDisplayMetrics()));
        setContentDescription(context.getString(R.string.meter_accessibility));
    }

    void update(boolean fresh) {
        if (!fresh) { Arrays.fill(peak, 0); Arrays.fill(rms, 0); }
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float rowHeight = getHeight() / 3f;
        for (int i = 0; i < LABELS.length; i++) {
            int row = i / 6;
            float step = getWidth() / (row == 2 ? 2f : 6f);
            float center = (i % 6 + .5f) * step;
            float start = row * rowHeight + 2 * dp;
            float bottom = start + rowHeight - 18 * dp;
            float width = Math.min(step * .58f, 22 * dp);
            float radius = 3 * dp;
            paint.setColor(surface);
            canvas.drawRoundRect(center - width / 2, start, center + width / 2, bottom, radius, radius, paint);
            paint.setColor(primary);
            float rmsY = bottom - level(rms[i]) * (bottom - start);
            if (rmsY < bottom) canvas.drawRoundRect(center - width / 2, rmsY, center + width / 2, bottom, radius, radius, paint);
            float peakY = bottom - level(peak[i]) * (bottom - start);
            if (peakY < bottom) canvas.drawRect(center - width / 2, peakY, center + width / 2, peakY + dp, paint);
            paint.setColor(text);
            canvas.drawText(LABELS[i], center, bottom + 13 * dp, paint);
        }
    }

    private static float level(float amplitude) {
        if (amplitude <= .001) return 0;
        return (float) Math.min(1, 1 + Math.log10(amplitude) / 3);
    }
}
