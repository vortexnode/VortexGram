package dev.vortexnode.vortexgram.extension;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.LinearLayout;
import android.widget.SeekBar;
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
            } catch (Throwable ignored) {
            }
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
        return isDark(ctx) ? 0xFF2C2C30 : 0xFFE6E6EA;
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
        lp.setMargins(dp(ctx, 12), 0, dp(ctx, 12), dp(ctx, 14));
        card.setLayoutParams(lp);
        return card;
    }

    public static TextView createSectionHeader(Context ctx, String title) {
        TextView tv = new TextView(ctx);
        tv.setText(title);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setTextColor(textSecondary(ctx));
        tv.setPadding(dp(ctx, 26), dp(ctx, 10), dp(ctx, 26), dp(ctx, 6));
        return tv;
    }

    public static View createDivider(Context ctx) {
        View v = new View(ctx);
        v.setBackgroundColor(dividerColor(ctx));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(ctx, 0.7f)));
        lp.setMargins(dp(ctx, 20), 0, dp(ctx, 20), 0);
        v.setLayoutParams(lp);
        return v;
    }

    public static View createTealDot(Context ctx) {
        View dot = new View(ctx);
        int size = dp(ctx, 7);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.setMarginStart(dp(ctx, 6));
        lp.gravity = Gravity.CENTER_VERTICAL;
        dot.setLayoutParams(lp);
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(TEAL_DOT_COLOR);
        dot.setBackground(gd);
        return dot;
    }

    public interface OnCheckedListener {
        void onChanged(boolean checked);
    }

    public interface OnSliderListener {
        void onValueChanged(int value);
    }

    /**
     * Native One UI 8 exact 32dp x 20dp animated switch without SwitchCompat/ThemeUtils dependencies.
     */
    public static final class OneUiSwitch extends View {
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF trackRect = new RectF();
        private boolean checked;
        private float progress;
        private int accentColor;
        private int trackOffColor;
        private ValueAnimator animator;
        private OnCheckedListener listener;

        public OneUiSwitch(Context ctx, boolean initial) {
            super(ctx);
            this.checked = initial;
            this.progress = initial ? 1f : 0f;
            this.accentColor = getAccentColor(ctx);
            this.trackOffColor = isDark(ctx) ? 0xFF4C4C52 : 0xFFB8B8C0;
            setClickable(true);
            setFocusable(true);
            setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    setChecked(!checked, true);
                }
            });
        }

        public void setOnCheckedListener(OnCheckedListener l) {
            this.listener = l;
        }

        public boolean isChecked() {
            return checked;
        }

        public void setChecked(boolean value, boolean notify) {
            if (this.checked == value) return;
            this.checked = value;
            if (animator != null) animator.cancel();
            animator = ValueAnimator.ofFloat(progress, value ? 1f : 0f);
            animator.setDuration(180);
            animator.setInterpolator(new DecelerateInterpolator());
            animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator a) {
                    progress = (Float) a.getAnimatedValue();
                    invalidate();
                }
            });
            animator.start();
            if (notify && listener != null) {
                listener.onChanged(value);
            }
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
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
            float cy = h / 2f;
            thumbPaint.setColor(Color.WHITE);
            canvas.drawCircle(cx, cy, thumbR, thumbPaint);
        }

        private static int blendColors(int from, int to, float ratio) {
            float inv = 1f - ratio;
            int a = Math.round(Color.alpha(from) * inv + Color.alpha(to) * ratio);
            int r = Math.round(Color.red(from) * inv + Color.red(to) * ratio);
            int g = Math.round(Color.green(from) * inv + Color.green(to) * ratio);
            int b = Math.round(Color.blue(from) * inv + Color.blue(to) * ratio);
            return Color.argb(a, r, g, b);
        }
    }

    public static LinearLayout createSwitchRow(
            Context ctx, String title, String subtitle, boolean initial,
            boolean showDot, final OnCheckedListener listener) {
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
        if (showDot) {
            titleLine.addView(createTealDot(ctx));
        }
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
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sw.setChecked(!sw.isChecked(), true);
            }
        });
        return row;
    }

    public static LinearLayout createActionRow(
            Context ctx, String title, String subtitle, boolean showDot, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(ctx, 20), dp(ctx, 14), dp(ctx, 20), dp(ctx, 14));
        row.setClickable(true);
        row.setFocusable(true);

        LinearLayout titleLine = new LinearLayout(ctx);
        titleLine.setOrientation(LinearLayout.HORIZONTAL);
        titleLine.setGravity(Gravity.CENTER_VERTICAL);
        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(title);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tvTitle.setTextColor(textPrimary(ctx));
        titleLine.addView(tvTitle);
        if (showDot) {
            titleLine.addView(createTealDot(ctx));
        }
        row.addView(titleLine);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvSub = new TextView(ctx);
            tvSub.setText(subtitle);
            tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            tvSub.setTextColor(textSecondary(ctx));
            tvSub.setPadding(0, dp(ctx, 2), 0, 0);
            row.addView(tvSub);
        }
        if (onClick != null) {
            row.setOnClickListener(onClick);
        }
        return row;
    }

    /**
     * One UI 8 slider: 4.5dp track, 18dp circular thumb with 2dp stroke, 10dp horizontal padding, live value readout.
     */
    public static LinearLayout createSliderRow(
            Context ctx, String title, final int min, final int max, int current,
            final String unitSuffix, boolean showDot, final OnSliderListener listener) {
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(ctx, 20), dp(ctx, 14), dp(ctx, 20), dp(ctx, 12));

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
        if (showDot) {
            titleWrap.addView(createTealDot(ctx));
        }

        final TextView tvVal = new TextView(ctx);
        tvVal.setText(current + " " + unitSuffix);
        tvVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvVal.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvVal.setTextColor(getAccentColor(ctx));

        header.addView(titleWrap);
        header.addView(tvVal);
        wrap.addView(header);

        SeekBar sb = new SeekBar(ctx);
        sb.setMax(max - min);
        sb.setProgress(Math.max(0, Math.min(max - min, current - min)));
        sb.setPadding(dp(ctx, 10), dp(ctx, 10), dp(ctx, 10), dp(ctx, 6));
        sb.setSplitTrack(false);

        int accent = getAccentColor(ctx);
        GradientDrawable bgTrack = new GradientDrawable();
        bgTrack.setColor(isDark(ctx) ? 0xFF3A3A40 : 0xFFD4D4DC);
        bgTrack.setCornerRadius(dpf(ctx, 2.25f));
        bgTrack.setSize(-1, dp(ctx, 4.5f));

        GradientDrawable fgTrack = new GradientDrawable();
        fgTrack.setColor(accent);
        fgTrack.setCornerRadius(dpf(ctx, 2.25f));
        fgTrack.setSize(-1, dp(ctx, 4.5f));

        LayerDrawable layers = new LayerDrawable(new android.graphics.drawable.Drawable[] {
            bgTrack,
            new ClipDrawable(fgTrack, Gravity.START, ClipDrawable.HORIZONTAL)
        });
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        sb.setProgressDrawable(layers);

        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setSize(dp(ctx, 18), dp(ctx, 18));
        thumb.setColor(Color.WHITE);
        thumb.setStroke(dp(ctx, 2), accent);
        sb.setThumb(thumb);
        sb.setThumbOffset(dp(ctx, 9));

        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int val = min + progress;
                tvVal.setText(val + " " + unitSuffix);
                if (fromUser && listener != null) {
                    listener.onValueChanged(val);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        wrap.addView(sb);
        return wrap;
    }
}
