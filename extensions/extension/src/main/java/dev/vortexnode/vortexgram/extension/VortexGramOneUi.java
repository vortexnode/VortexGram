package dev.vortexnode.vortexgram.extension;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class VortexGramOneUi {
    public static final int TEAL_DOT_COLOR = 0xFF00BFA5;

    private VortexGramOneUi() {}

    public static int dp(Context ctx, float dp) {
        return Math.round(TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, dp, ctx.getResources().getDisplayMetrics()
        ));
    }

    public static float dpf(Context ctx, float dp) {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, dp, ctx.getResources().getDisplayMetrics()
        );
    }

    public static boolean isDark(Context ctx) {
        int mask = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mask == Configuration.UI_MODE_NIGHT_YES;
    }

    public static int getAccentColor(Context ctx) {
        boolean dark = isDark(ctx);
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                int resId = dark ? android.R.color.system_accent1_200 : android.R.color.system_accent1_600;
                return ctx.getResources().getColor(resId, ctx.getTheme());
            } catch (Throwable ignored) {}
        }
        return dark ? 0xFF3E91FF : 0xFF0381FE;
    }

    public static int bgColor(Context ctx) {
        return isDark(ctx) ? 0xFF000000 : 0xFFF6F6F8;
    }

    public static int cardColor(Context ctx) {
        return isDark(ctx) ? 0xFF17171A : 0xFFFFFFFF;
    }

    public static int textPrimary(Context ctx) {
        return isDark(ctx) ? 0xFFFAFAFC : 0xFF010102;
    }

    public static int textSecondary(Context ctx) {
        return isDark(ctx) ? 0xFF9E9EA6 : 0xFF6B6B73;
    }

    public static int dividerColor(Context ctx) {
        return isDark(ctx) ? 0xFF28282D : 0xFFE6E6EA;
    }

    public static LinearLayout createCard(Context ctx) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cardColor(ctx));
        bg.setCornerRadius(dpf(ctx, 26f));
        card.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.setMargins(dp(ctx, 12), 0, dp(ctx, 12), dp(ctx, 12));
        card.setLayoutParams(lp);
        return card;
    }

    public static TextView createSectionHeader(Context ctx, String title) {
        TextView tv = new TextView(ctx);
        tv.setText(title);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setTextColor(textSecondary(ctx));
        tv.setPadding(dp(ctx, 26), dp(ctx, 8), dp(ctx, 26), dp(ctx, 6));
        return tv;
    }

    public static View createDivider(Context ctx) {
        View v = new View(ctx);
        v.setBackgroundColor(dividerColor(ctx));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(ctx, 0.7f))
        );
        lp.setMargins(dp(ctx, 20), 0, dp(ctx, 20), 0);
        v.setLayoutParams(lp);
        return v;
    }

    public static View createTealDot(Context ctx) {
        View dot = new View(ctx);
        int size = dp(ctx, 7);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.setMarginStart(dp(ctx, 7));
        lp.gravity = Gravity.CENTER_VERTICAL;
        dot.setLayoutParams(lp);
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(TEAL_DOT_COLOR);
        dot.setBackground(gd);
        return dot;
    }

    public static View createIconBadge(Context ctx, String symbol, int bgColor) {
        TextView badge = new TextView(ctx);
        int sz = dp(ctx, 36);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
        lp.setMarginEnd(dp(ctx, 14));
        lp.gravity = Gravity.CENTER_VERTICAL;
        badge.setLayoutParams(lp);
        badge.setGravity(Gravity.CENTER);
        badge.setText(symbol);
        badge.setTextColor(Color.WHITE);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bgColor);
        gd.setCornerRadius(dpf(ctx, 12f));
        badge.setBackground(gd);
        return badge;
    }

    /** Crisp vector chevron drawn on Canvas (true One UI 8 stroke caps). */
    public static final class VectorChevron extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final boolean left;

        public VectorChevron(Context ctx, boolean pointLeft, int color) {
            super(ctx);
            this.left = pointLeft;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dpf(ctx, 2.1f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int s = dp(getContext(), 22);
            setMeasuredDimension(s, s);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float cx = w / 2f;
            float cy = h / 2f;
            float dx = dpf(getContext(), 4.2f);
            float dy = dpf(getContext(), 6.8f);
            path.reset();
            if (left) {
                path.moveTo(cx + dx * 0.6f, cy - dy);
                path.lineTo(cx - dx, cy);
                path.lineTo(cx + dx * 0.6f, cy + dy);
            } else {
                path.moveTo(cx - dx * 0.6f, cy - dy);
                path.lineTo(cx + dx, cy);
                path.lineTo(cx - dx * 0.6f, cy + dy);
            }
            canvas.drawPath(path, paint);
        }
    }

    public interface OnCheckedListener { void onChanged(boolean checked); }
    public interface OnSliderListener { void onValueChanged(int value); }

    /** Exact One UI 8 32dp x 20dp animated switch. */
    public static final class OneUiSwitch extends View {
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF trackRect = new RectF();
        private boolean checked;
        private float progress;
        private final int accentColor;
        private final int trackOffColor;
        private ValueAnimator animator;
        private OnCheckedListener listener;

        public OneUiSwitch(Context ctx, boolean initial) {
            super(ctx);
            this.checked = initial;
            this.progress = initial ? 1f : 0f;
            this.accentColor = getAccentColor(ctx);
            this.trackOffColor = isDark(ctx) ? 0xFF4C4C52 : 0xFFB8B8C0;
            setClickable(true);
            setOnClickListener(v -> setChecked(!checked, true));
        }

        public void setOnCheckedListener(OnCheckedListener l) { this.listener = l; }
        public boolean isChecked() { return checked; }

        public void setChecked(boolean value, boolean notify) {
            if (this.checked == value) return;
            this.checked = value;
            if (animator != null) animator.cancel();
            animator = ValueAnimator.ofFloat(progress, value ? 1f : 0f);
            animator.setDuration(180);
            animator.setInterpolator(new DecelerateInterpolator());
            animator.addUpdateListener(a -> {
                progress = (Float) a.getAnimatedValue();
                invalidate();
            });
            animator.start();
            if (notify && listener != null) listener.onChanged(value);
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            setMeasuredDimension(dp(getContext(), 32), dp(getContext(), 20));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float r = h / 2f;
            trackRect.set(0, 0, w, h);
            trackPaint.setColor(blendColors(trackOffColor, accentColor, progress));
            canvas.drawRoundRect(trackRect, r, r, trackPaint);

            float pad = dpf(getContext(), 2.2f);
            float thumbR = (h - pad * 2f) / 2f;
            float cx = pad + thumbR + progress * (w - (pad + thumbR) * 2f);
            thumbPaint.setColor(Color.WHITE);
            canvas.drawCircle(cx, h / 2f, thumbR, thumbPaint);
        }

        private static int blendColors(int from, int to, float ratio) {
            float inv = 1f - ratio;
            return Color.argb(
                Math.round(Color.alpha(from) * inv + Color.alpha(to) * ratio),
                Math.round(Color.red(from) * inv + Color.red(to) * ratio),
                Math.round(Color.green(from) * inv + Color.green(to) * ratio),
                Math.round(Color.blue(from) * inv + Color.blue(to) * ratio)
            );
        }
    }

    /** Custom Canvas One UI 8 slider: exact 4.5dp track, 18dp thumb (2dp stroke), 10dp horizontal padding, halo on drag. */
    public static final class OneUiSlider extends View {
        private final Paint trackBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint trackFgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();

        private final int min;
        private final int max;
        private int value;
        private boolean dragging = false;
        private OnSliderListener listener;

        public OneUiSlider(Context ctx, int min, int max, int current) {
            super(ctx);
            this.min = min;
            this.max = Math.max(min + 1, max);
            this.value = Math.max(min, Math.min(max, current));

            int accent = getAccentColor(ctx);
            trackBgPaint.setColor(isDark(ctx) ? 0xFF3A3A40 : 0xFFD4D4DC);
            trackFgPaint.setColor(accent);
            thumbFillPaint.setColor(Color.WHITE);
            thumbStrokePaint.setColor(accent);
            thumbStrokePaint.setStyle(Paint.Style.STROKE);
            thumbStrokePaint.setStrokeWidth(dpf(ctx, 2.0f));
            haloPaint.setColor(Color.argb(55, Color.red(accent), Color.green(accent), Color.blue(accent)));
        }

        public void setOnSliderListener(OnSliderListener l) { this.listener = l; }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            setMeasuredDimension(MeasureSpec.getSize(wSpec), dp(getContext(), 34));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float padX = dpf(getContext(), 10f);
            float trackH = dpf(getContext(), 4.5f);
            float thumbR = dpf(getContext(), 9f);
            float cy = getHeight() / 2f;
            float left = padX;
            float right = getWidth() - padX;
            float span = Math.max(1f, right - left);
            float frac = (float) (value - min) / (float) (max - min);
            float cx = left + frac * span;

            rect.set(left, cy - trackH / 2f, right, cy + trackH / 2f);
            canvas.drawRoundRect(rect, trackH / 2f, trackH / 2f, trackBgPaint);

            rect.set(left, cy - trackH / 2f, cx, cy + trackH / 2f);
            canvas.drawRoundRect(rect, trackH / 2f, trackH / 2f, trackFgPaint);

            if (dragging) {
                canvas.drawCircle(cx, cy, dpf(getContext(), 15f), haloPaint);
            }
            canvas.drawCircle(cx, cy, thumbR - dpf(getContext(), 1f), thumbFillPaint);
            canvas.drawCircle(cx, cy, thumbR - dpf(getContext(), 1f), thumbStrokePaint);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            float padX = dpf(getContext(), 10f);
            float span = Math.max(1f, getWidth() - padX * 2f);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragging = true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    updateFromX(event.getX(), padX, span);
                    invalidate();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    updateFromX(event.getX(), padX, span);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    updateFromX(event.getX(), padX, span);
                    invalidate();
                    return true;
            }
            return super.onTouchEvent(event);
        }

        private void updateFromX(float x, float padX, float span) {
            float frac = Math.max(0f, Math.min(1f, (x - padX) / span));
            int next = min + Math.round(frac * (max - min));
            if (next != value) {
                value = next;
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                if (listener != null) listener.onValueChanged(value);
                invalidate();
            }
        }
    }

    public static LinearLayout createNavRow(
            Context ctx, String iconSymbol, int iconBg, String title, String subtitle,
            boolean showDot, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(ctx, 18), dp(ctx, 14), dp(ctx, 18), dp(ctx, 14));
        row.setClickable(true);

        row.addView(createIconBadge(ctx, iconSymbol, iconBg));

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout titleLine = new LinearLayout(ctx);
        titleLine.setOrientation(LinearLayout.HORIZONTAL);
        titleLine.setGravity(Gravity.CENTER_VERTICAL);
        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(title);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tvTitle.setTextColor(textPrimary(ctx));
        titleLine.addView(tvTitle);
        if (showDot) titleLine.addView(createTealDot(ctx));
        textCol.addView(titleLine);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvSub = new TextView(ctx);
            tvSub.setText(subtitle);
            tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            tvSub.setTextColor(textSecondary(ctx));
            tvSub.setPadding(0, dp(ctx, 2), 0, 0);
            textCol.addView(tvSub);
        }

        row.addView(textCol);
        row.addView(new VectorChevron(ctx, false, textSecondary(ctx)));
        row.setOnClickListener(onClick);
        return row;
    }

    public static LinearLayout createSwitchRow(
            Context ctx, String title, String subtitle, boolean initial,
            boolean showDot, OnCheckedListener listener) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(ctx, 20), dp(ctx, 14), dp(ctx, 20), dp(ctx, 14));

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textLp.setMarginEnd(dp(ctx, 14));
        textCol.setLayoutParams(textLp);

        LinearLayout titleLine = new LinearLayout(ctx);
        titleLine.setOrientation(LinearLayout.HORIZONTAL);
        titleLine.setGravity(Gravity.CENTER_VERTICAL);
        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(title);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tvTitle.setTextColor(textPrimary(ctx));
        titleLine.addView(tvTitle);
        if (showDot) titleLine.addView(createTealDot(ctx));
        textCol.addView(titleLine);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvSub = new TextView(ctx);
            tvSub.setText(subtitle);
            tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            tvSub.setTextColor(textSecondary(ctx));
            tvSub.setPadding(0, dp(ctx, 2), 0, 0);
            textCol.addView(tvSub);
        }

        final OneUiSwitch sw = new OneUiSwitch(ctx, initial);
        sw.setOnCheckedListener(listener);
        row.addView(textCol);
        row.addView(sw);
        row.setOnClickListener(v -> sw.setChecked(!sw.isChecked(), true));
        return row;
    }

    public static LinearLayout createActionRow(
            Context ctx, String title, String subtitle, boolean showDot, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(ctx, 20), dp(ctx, 14), dp(ctx, 20), dp(ctx, 14));
        row.setClickable(true);

        LinearLayout titleLine = new LinearLayout(ctx);
        titleLine.setOrientation(LinearLayout.HORIZONTAL);
        titleLine.setGravity(Gravity.CENTER_VERTICAL);
        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(title);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tvTitle.setTextColor(textPrimary(ctx));
        titleLine.addView(tvTitle);
        if (showDot) titleLine.addView(createTealDot(ctx));
        row.addView(titleLine);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvSub = new TextView(ctx);
            tvSub.setText(subtitle);
            tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            tvSub.setTextColor(textSecondary(ctx));
            tvSub.setPadding(0, dp(ctx, 2), 0, 0);
            row.addView(tvSub);
        }
        if (onClick != null) row.setOnClickListener(onClick);
        return row;
    }

    public static LinearLayout createSliderRow(
            Context ctx, String title, int min, int max, int current,
            final String unitSuffix, boolean showDot, final OnSliderListener listener) {
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(ctx, 20), dp(ctx, 14), dp(ctx, 20), dp(ctx, 8));

        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleWrap = new LinearLayout(ctx);
        titleWrap.setOrientation(LinearLayout.HORIZONTAL);
        titleWrap.setGravity(Gravity.CENTER_VERTICAL);
        titleWrap.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(title);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tvTitle.setTextColor(textPrimary(ctx));
        titleWrap.addView(tvTitle);
        if (showDot) titleWrap.addView(createTealDot(ctx));

        final TextView tvVal = new TextView(ctx);
        tvVal.setText(current + " " + unitSuffix);
        tvVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvVal.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvVal.setTextColor(getAccentColor(ctx));

        header.addView(titleWrap);
        header.addView(tvVal);
        wrap.addView(header);

        OneUiSlider slider = new OneUiSlider(ctx, min, max, current);
        slider.setOnSliderListener(val -> {
            tvVal.setText(val + " " + unitSuffix);
            if (listener != null) listener.onValueChanged(val);
        });
        wrap.addView(slider, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        return wrap;
    }
}
