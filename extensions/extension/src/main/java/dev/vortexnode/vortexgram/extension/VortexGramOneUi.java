package dev.vortexnode.vortexgram.extension;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.view.Window;
import android.view.WindowInsetsController;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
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

    public static final int ICON_INTERFACE = 1;
    public static final int ICON_PRIVACY = 2;
    public static final int ICON_UPDATES = 3;
    public static final int ICON_LOGS = 4;
    public static final int ICON_ABOUT = 5;
    public static final int ICON_CHATS = 6;
    public static final int ICON_MEDIA = 7;
    public static final int ICON_CHAT_LIST = 8;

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

    public static boolean isSystemDark(Context ctx) {
        if (ctx == null) return false;
        int mask = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mask == Configuration.UI_MODE_NIGHT_YES;
    }

    public static boolean isDark(Context ctx) {
        Boolean tgDark = VortexGramHooks.getTelegramThemeDarkOrNull(ctx);
        if (tgDark != null) return tgDark;
        return isSystemDark(ctx);
    }

    @SuppressWarnings("deprecation")
    public static void applySystemBars(final Activity activity) {
        if (activity == null) return;
        try {
            final boolean dark = isDark(activity);
            final int bg = bgColor(activity);
            final Window window = activity.getWindow();
            if (window == null) return;
            window.setStatusBarColor(bg);
            window.setNavigationBarColor(bg);
            final Runnable applyAppearance = new Runnable() {
                @Override
                public void run() {
                    try {
                        View decor = window.getDecorView();
                        if (decor == null) return;
                        if (Build.VERSION.SDK_INT >= 30) {
                            WindowInsetsController ctrl = window.getInsetsController();
                            if (ctrl != null) {
                                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                                ctrl.setSystemBarsAppearance(dark ? 0 : mask, mask);
                            }
                        } else if (Build.VERSION.SDK_INT >= 23) {
                            int flags = decor.getSystemUiVisibility();
                            if (dark) {
                                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                                if (Build.VERSION.SDK_INT >= 26) {
                                    flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                                }
                            } else {
                                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                                if (Build.VERSION.SDK_INT >= 26) {
                                    flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                                }
                            }
                            decor.setSystemUiVisibility(flags);
                        }
                    } catch (Throwable ignored) {}
                }
            };
            applyAppearance.run();
            View decor = window.getDecorView();
            if (decor != null) {
                decor.post(applyAppearance);
            }
        } catch (Throwable ignored) {}
    }

    public static int getAccentColor(Context ctx) {
        boolean dark = isDark(ctx);
        if (VortexGramMonet.isSystemMonetActive(ctx)) {
            try {
                int resId = dark ? android.R.color.system_accent1_200 : android.R.color.system_accent1_400;
                return ctx.getResources().getColor(resId, ctx.getTheme());
            } catch (Throwable ignored) {}
        }
        int fallback = dark ? 0xFF52A8E8 : 0xFF2481CC;
        try {
            int tgAccent = VortexGramHooks.getTelegramThemeColor(ctx, "windowBackgroundWhiteBlueText4", 0);
            if (tgAccent != 0 && (tgAccent >>> 24) >= 0x80) {
                return tgAccent | 0xFF000000;
            }
        } catch (Throwable ignored) {}
        return fallback;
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

    public static int rippleColor(Context ctx) {
        return isDark(ctx) ? 0x26FFFFFF : 0x18000000;
    }

    public static TextView createSectionHeader(Context ctx, String title) {
        TextView tv = new TextView(ctx);
        tv.setText(title);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setTextColor(textSecondary(ctx));
        tv.setPadding(dp(ctx, 26), dp(ctx, 10), dp(ctx, 26), dp(ctx, 4));
        return tv;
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

    public static RippleDrawable createRoundedRipple(Context ctx, int fillColor, float cornerDp) {
        GradientDrawable content = new GradientDrawable();
        content.setColor(fillColor);
        content.setCornerRadius(dpf(ctx, cornerDp));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dpf(ctx, cornerDp));
        return new RippleDrawable(ColorStateList.valueOf(rippleColor(ctx)), content, mask);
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

    public static View createVectorIconBadge(Context ctx, int iconType, int bgColor) {
        if (iconType == ICON_ABOUT) {
            return createVortexSquircleIcon(ctx, 36, 16);
        }
        VectorIconBadge badge = new VectorIconBadge(ctx, iconType, bgColor);
        int size = dp(ctx, 36);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.setMarginEnd(dp(ctx, 16));
        badge.setLayoutParams(lp);
        return badge;
    }

    public static View createCircularMonogram(Context ctx, String letter, int bgColor, int sizeDp, int marginEndDp) {
        TextView tv = new TextView(ctx);
        tv.setText(letter);
        tv.setGravity(Gravity.CENTER);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        int size = dp(ctx, sizeDp);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.setMarginEnd(dp(ctx, marginEndDp));
        tv.setLayoutParams(lp);
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(bgColor);
        tv.setBackground(gd);
        return tv;
    }

    public static class VectorIconBadge extends View {
        private final int iconType;
        private final int bgColor;
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final Path path = new Path();

        public VectorIconBadge(Context ctx, int iconType, int bgColor) {
            super(ctx);
            this.iconType = iconType;
            this.bgColor = bgColor;
            bgPaint.setStyle(Paint.Style.FILL);
            bgPaint.setColor(bgColor);
            fgPaint.setColor(Color.WHITE);
            fgPaint.setStrokeCap(Paint.Cap.ROUND);
            fgPaint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float r = dpf(getContext(), 11f);
            rect.set(0, 0, w, h);
            canvas.drawRoundRect(rect, r, r, bgPaint);

            float cx = w / 2f;
            float cy = h / 2f;
            float sw = dpf(getContext(), 2f);
            fgPaint.setStrokeWidth(sw);

            if (iconType == ICON_INTERFACE) {
                // Clean One UI slider icon
                fgPaint.setStyle(Paint.Style.STROKE);
                float lx = w * 0.27f;
                float rx = w * 0.73f;
                float y1 = h * 0.37f;
                float y2 = h * 0.63f;
                canvas.drawLine(lx, y1, rx, y1, fgPaint);
                canvas.drawLine(lx, y2, rx, y2, fgPaint);
                fgPaint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(w * 0.60f, y1, dpf(getContext(), 2.8f), fgPaint);
                canvas.drawCircle(w * 0.40f, y2, dpf(getContext(), 2.8f), fgPaint);
            } else if (iconType == ICON_PRIVACY) {
                // Clean shield outline
                fgPaint.setStyle(Paint.Style.STROKE);
                path.reset();
                path.moveTo(cx, h * 0.24f);
                path.lineTo(w * 0.72f, h * 0.33f);
                path.lineTo(w * 0.70f, h * 0.54f);
                path.quadTo(w * 0.66f, h * 0.70f, cx, h * 0.77f);
                path.quadTo(w * 0.34f, h * 0.70f, w * 0.30f, h * 0.54f);
                path.lineTo(w * 0.28f, h * 0.33f);
                path.close();
                canvas.drawPath(path, fgPaint);
                path.reset();
                path.moveTo(w * 0.41f, h * 0.50f);
                path.lineTo(w * 0.48f, h * 0.57f);
                path.lineTo(w * 0.61f, h * 0.43f);
                canvas.drawPath(path, fgPaint);
            } else if (iconType == ICON_UPDATES) {
                // Clean key outline
                fgPaint.setStyle(Paint.Style.STROKE);
                canvas.drawCircle(w * 0.39f, cy, dpf(getContext(), 4.2f), fgPaint);
                canvas.drawLine(w * 0.49f, cy, w * 0.74f, cy, fgPaint);
                canvas.drawLine(w * 0.66f, cy, w * 0.66f, h * 0.60f, fgPaint);
                canvas.drawLine(w * 0.74f, cy, w * 0.74f, h * 0.58f, fgPaint);
            } else if (iconType == ICON_LOGS) {
                // Clean terminal chevron + line
                fgPaint.setStyle(Paint.Style.STROKE);
                path.reset();
                path.moveTo(w * 0.30f, h * 0.36f);
                path.lineTo(w * 0.46f, cy);
                path.lineTo(w * 0.30f, h * 0.64f);
                canvas.drawPath(path, fgPaint);
                canvas.drawLine(w * 0.52f, h * 0.62f, w * 0.72f, h * 0.62f, fgPaint);
            } else if (iconType == ICON_CHATS) {
                // Clean rounded speech bubble with two message lines
                fgPaint.setStyle(Paint.Style.STROKE);
                RectF bubble = new RectF(w * 0.25f, h * 0.27f, w * 0.75f, h * 0.65f);
                canvas.drawRoundRect(bubble, dpf(getContext(), 5.5f), dpf(getContext(), 5.5f), fgPaint);
                path.reset();
                path.moveTo(w * 0.36f, h * 0.65f);
                path.lineTo(w * 0.30f, h * 0.76f);
                path.lineTo(w * 0.48f, h * 0.65f);
                canvas.drawPath(path, fgPaint);
                canvas.drawLine(w * 0.37f, h * 0.42f, w * 0.63f, h * 0.42f, fgPaint);
                canvas.drawLine(w * 0.37f, h * 0.52f, w * 0.55f, h * 0.52f, fgPaint);
            } else if (iconType == ICON_MEDIA) {
                // Clean rounded play triangle inside media frame
                fgPaint.setStyle(Paint.Style.STROKE);
                RectF frame = new RectF(w * 0.25f, h * 0.27f, w * 0.75f, h * 0.73f);
                canvas.drawRoundRect(frame, dpf(getContext(), 5.5f), dpf(getContext(), 5.5f), fgPaint);
                fgPaint.setStyle(Paint.Style.FILL);
                path.reset();
                path.moveTo(w * 0.43f, h * 0.39f);
                path.lineTo(w * 0.62f, cy);
                path.lineTo(w * 0.43f, h * 0.61f);
                path.close();
                canvas.drawPath(path, fgPaint);
            } else if (iconType == ICON_CHAT_LIST) {
                // Clean rounded folder icon for Chat List & Folders
                fgPaint.setStyle(Paint.Style.STROKE);
                path.reset();
                path.moveTo(w * 0.24f, h * 0.34f);
                path.lineTo(w * 0.44f, h * 0.34f);
                path.lineTo(w * 0.50f, h * 0.41f);
                path.lineTo(w * 0.76f, h * 0.41f);
                path.lineTo(w * 0.76f, h * 0.70f);
                path.lineTo(w * 0.24f, h * 0.70f);
                path.close();
                canvas.drawPath(path, fgPaint);
            } else {
                // Crisp 'V' monogram for About
                fgPaint.setStyle(Paint.Style.STROKE);
                fgPaint.setStrokeWidth(dpf(getContext(), 2.6f));
                path.reset();
                path.moveTo(w * 0.31f, h * 0.32f);
                path.lineTo(cx, h * 0.69f);
                path.lineTo(w * 0.69f, h * 0.32f);
                canvas.drawPath(path, fgPaint);
            }
        }
    }

    public static class VectorChevron extends View {
        private final boolean left;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        public VectorChevron(Context ctx, boolean left, int color) {
            super(ctx);
            this.left = left;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dpf(ctx, 2.2f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int s = dp(getContext(), left ? 24 : 18);
            setMeasuredDimension(s, s);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float cx = w / 2f;
            float cy = h / 2f;
            float dx = dpf(getContext(), left ? 4.5f : 3.2f);
            float dy = dpf(getContext(), left ? 8.2f : 5.6f);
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

    public static class OneUiSwitch extends View {
        private boolean checked;
        private float progress;
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF trackRect = new RectF();
        private final int onTrackColor;
        private final int offTrackColor;
        private OnCheckedChangeListener listener;

        public interface OnCheckedChangeListener {
            void onChanged(boolean checked);
        }

        public OneUiSwitch(Context ctx, boolean initial) {
            super(ctx);
            this.checked = initial;
            this.progress = initial ? 1f : 0f;
            this.onTrackColor = getAccentColor(ctx);
            this.offTrackColor = isDark(ctx) ? 0xFF4A4A52 : 0xFFC5C5CC;
            thumbPaint.setColor(Color.WHITE);
        }

        public void setOnCheckedChangeListener(OnCheckedChangeListener l) {
            this.listener = l;
        }

        public boolean isChecked() { return checked; }

        public void setChecked(boolean value, boolean notify) {
            if (this.checked == value) return;
            this.checked = value;
            ValueAnimator anim = ValueAnimator.ofFloat(progress, value ? 1f : 0f);
            anim.setDuration(180);
            anim.setInterpolator(new DecelerateInterpolator());
            anim.addUpdateListener(a -> {
                progress = (Float) a.getAnimatedValue();
                invalidate();
            });
            anim.start();
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            if (notify && listener != null) listener.onChanged(value);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            setMeasuredDimension(dp(getContext(), 40), dp(getContext(), 22));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float r = h / 2f;
            trackRect.set(0, 0, w, h);
            trackPaint.setColor(blendColor(offTrackColor, onTrackColor, progress));
            canvas.drawRoundRect(trackRect, r, r, trackPaint);

            float pad = dpf(getContext(), 2.5f);
            float thumbR = r - pad;
            float cx = pad + thumbR + progress * (w - 2f * (pad + thumbR));
            canvas.drawCircle(cx, r, thumbR, thumbPaint);
        }

        private static int blendColor(int c1, int c2, float ratio) {
            float inv = 1f - ratio;
            int a = Math.round(Color.alpha(c1) * inv + Color.alpha(c2) * ratio);
            int r = Math.round(Color.red(c1) * inv + Color.red(c2) * ratio);
            int g = Math.round(Color.green(c1) * inv + Color.green(c2) * ratio);
            int b = Math.round(Color.blue(c1) * inv + Color.blue(c2) * ratio);
            return Color.argb(a, r, g, b);
        }
    }

    /** Unified One UI 8 slider: thick 14dp rounded capsule track + dark-core thumb with crisp accent ring. */
    public static class OneUiSlider extends View {
        private final int min;
        private final int max;
        private int value;
        private boolean dragging;
        private final int accent;
        private final int inactiveTrack;
        private final int thumbCoreColor;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private OnValueChangeListener listener;

        public interface OnValueChangeListener {
            void onChanged(int value);
        }

        public OneUiSlider(Context ctx, int min, int max, int initial) {
            super(ctx);
            this.min = min;
            this.max = max;
            this.value = Math.max(min, Math.min(max, initial));
            this.accent = getAccentColor(ctx);
            this.inactiveTrack = isDark(ctx) ? 0xFF343342 : 0xFFD9D8E4;
            this.thumbCoreColor = cardColor(ctx);
        }

        public void setOnValueChangeListener(OnValueChangeListener l) {
            this.listener = l;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int w = MeasureSpec.getSize(widthMeasureSpec);
            setMeasuredDimension(w, dp(getContext(), 38));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float cy = h / 2f;
            float thumbOuterR = dpf(getContext(), dragging ? 11.5f : 10f);
            float padX = dpf(getContext(), 12f);
            float trackH = dpf(getContext(), 14f);
            float trackR = trackH / 2f;
            float usable = Math.max(1f, w - 2f * padX);
            float frac = (max > min) ? (float) (value - min) / (float) (max - min) : 0f;
            float cx = padX + frac * usable;

            // Inactive full capsule track
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(inactiveTrack);
            rect.set(padX - trackR * 0.6f, cy - trackH / 2f, w - padX + trackR * 0.6f, cy + trackH / 2f);
            canvas.drawRoundRect(rect, trackR, trackR, paint);

            // Active filled capsule track
            paint.setColor(accent);
            rect.set(padX - trackR * 0.6f, cy - trackH / 2f, Math.max(padX, cx), cy + trackH / 2f);
            canvas.drawRoundRect(rect, trackR, trackR, paint);

            // Subtle touch halo while dragging
            if (dragging) {
                paint.setColor((accent & 0x00FFFFFF) | 0x2E000000);
                canvas.drawCircle(cx, cy, dpf(getContext(), 18f), paint);
            }

            // Dark-core thumb matching One UI 8 Settings slider
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(thumbCoreColor);
            canvas.drawCircle(cx, cy, thumbOuterR, paint);

            // Accent ring stroke around dark core
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dpf(getContext(), 2.2f));
            paint.setColor(accent);
            canvas.drawCircle(cx, cy, thumbOuterR - dpf(getContext(), 1.1f), paint);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                dragging = true;
                getParent().requestDisallowInterceptTouchEvent(true);
                updateFromX(event.getX());
                invalidate();
                return true;
            } else if (action == MotionEvent.ACTION_MOVE) {
                updateFromX(event.getX());
                return true;
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                dragging = false;
                getParent().requestDisallowInterceptTouchEvent(false);
                invalidate();
                return true;
            }
            return super.onTouchEvent(event);
        }

        private void updateFromX(float x) {
            float padX = dpf(getContext(), 12f);
            float usable = Math.max(1f, getWidth() - 2f * padX);
            float frac = Math.max(0f, Math.min(1f, (x - padX) / usable));
            int next = min + Math.round(frac * (max - min));
            if (next != value) {
                value = next;
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                if (listener != null) listener.onChanged(value);
                invalidate();
            }
        }
    }

    public static LinearLayout createNavRow(
        Context ctx, int iconType, int iconBg, String title, String subtitle, boolean isNew, View.OnClickListener onClick
    ) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(ctx, 18), dp(ctx, 14), dp(ctx, 18), dp(ctx, 14));
        row.setClickable(true);
        row.setFocusable(true);
        row.setBackground(createRoundedRipple(ctx, Color.TRANSPARENT, 20f));

        row.addView(createVectorIconBadge(ctx, iconType, iconBg));

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        textCol.setPadding(0, 0, dp(ctx, 10), 0);

        LinearLayout titleRow = new LinearLayout(ctx);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(title);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvTitle.setTextColor(textPrimary(ctx));
        tvTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(tvTitle);
        if (isNew) {
            titleRow.addView(createTealDot(ctx));
        }
        textCol.addView(titleRow);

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

    public static LinearLayout createSubNavRow(
        Context ctx, String title, String subtitle, boolean isNew, View.OnClickListener onClick
    ) {
        isNew = isNew || VortexGramPrefs.isAutoDotActiveForTitle(ctx, title);
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(ctx, 20), dp(ctx, 15), dp(ctx, 18), dp(ctx, 15));
        row.setClickable(true);
        row.setFocusable(true);
        row.setBackground(createRoundedRipple(ctx, Color.TRANSPARENT, 20f));

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        textCol.setPadding(0, 0, dp(ctx, 10), 0);

        LinearLayout titleRow = new LinearLayout(ctx);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(title);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvTitle.setTextColor(textPrimary(ctx));
        titleRow.addView(tvTitle);
        if (isNew) {
            titleRow.addView(createTealDot(ctx));
        }
        textCol.addView(titleRow);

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
        Context ctx, String title, String subtitle, boolean checked, boolean isNew, OneUiSwitch.OnCheckedChangeListener listener
    ) {
        isNew = isNew || VortexGramPrefs.isAutoDotActiveForTitle(ctx, title);
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(ctx, 20), dp(ctx, 15), dp(ctx, 18), dp(ctx, 15));
        row.setClickable(true);
        row.setFocusable(true);
        row.setBackground(createRoundedRipple(ctx, Color.TRANSPARENT, 20f));

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        textCol.setPadding(0, 0, dp(ctx, 14), 0);

        LinearLayout titleRow = new LinearLayout(ctx);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(titleWithOptionalDot(title, isNew));
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvTitle.setTextColor(textPrimary(ctx));
        textCol.addView(tvTitle);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvSub = new TextView(ctx);
            tvSub.setText(subtitle);
            tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            tvSub.setTextColor(textSecondary(ctx));
            tvSub.setPadding(0, dp(ctx, 3), 0, 0);
            textCol.addView(tvSub);
        }

        OneUiSwitch sw = new OneUiSwitch(ctx, checked);
        sw.setOnCheckedChangeListener(listener);

        row.addView(textCol);
        row.addView(sw);
        row.setOnClickListener(v -> sw.setChecked(!sw.isChecked(), true));
        return row;
    }

    public static LinearLayout createActionRow(
        Context ctx, String title, String subtitle, boolean isNew, View.OnClickListener onClick
    ) {
        isNew = isNew || VortexGramPrefs.isAutoDotActiveForTitle(ctx, title);
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(ctx, 20), dp(ctx, 15), dp(ctx, 20), dp(ctx, 15));
        row.setClickable(true);
        row.setFocusable(true);
        row.setBackground(createRoundedRipple(ctx, Color.TRANSPARENT, 20f));

        LinearLayout titleRow = new LinearLayout(ctx);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(title);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvTitle.setTextColor(textPrimary(ctx));
        titleRow.addView(tvTitle);
        if (isNew) {
            titleRow.addView(createTealDot(ctx));
        }
        row.addView(titleRow);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvSub = new TextView(ctx);
            tvSub.setText(subtitle);
            tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            tvSub.setTextColor(textSecondary(ctx));
            tvSub.setPadding(0, dp(ctx, 3), 0, 0);
            row.addView(tvSub);
        }

        row.setOnClickListener(onClick);
        return row;
    }

    /**
     * Action row with a theme-accented clickable path badge (Material You or active Telegram accent).
     */
    public static LinearLayout createFolderBadgeRow(
        Context ctx,
        String title,
        String pathText,
        View.OnClickListener onClick,
        View.OnLongClickListener onLongClick
    ) {
        boolean dark = isDark(ctx);
        int accent = getAccentColor(ctx);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(ctx, 18), dp(ctx, 14), dp(ctx, 18), dp(ctx, 15));
        row.setBackground(createRoundedRipple(ctx, Color.TRANSPARENT, 0f));
        row.setClickable(true);
        row.setFocusable(true);
        row.setOnClickListener(onClick);
        if (onLongClick != null) {
            row.setOnLongClickListener(onLongClick);
        }

        TextView titleTv = new TextView(ctx);
        titleTv.setText(titleWithOptionalDot(title, VortexGramPrefs.isAutoDotActiveForTitle(ctx, title)));
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        titleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        titleTv.setTextColor(textPrimary(ctx));
        row.addView(titleTv);

        LinearLayout badge = new LinearLayout(ctx);
        badge.setOrientation(LinearLayout.HORIZONTAL);
        badge.setGravity(Gravity.CENTER_VERTICAL);
        badge.setPadding(dp(ctx, 12), dp(ctx, 7), dp(ctx, 14), dp(ctx, 7));

        int fillColor = (accent & 0x00FFFFFF) | (dark ? 0x22000000 : 0x18000000);
        int strokeColor = (accent & 0x00FFFFFF) | (dark ? 0x55000000 : 0x48000000);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(fillColor);
        bg.setCornerRadius(dpf(ctx, 18f));
        bg.setStroke(Math.max(1, dp(ctx, 1)), strokeColor);

        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dpf(ctx, 18f));
        int badgeRipple = (accent & 0x00FFFFFF) | (dark ? 0x33000000 : 0x26000000);
        badge.setBackground(new RippleDrawable(ColorStateList.valueOf(badgeRipple), bg, mask));
        badge.setClickable(true);
        badge.setFocusable(true);
        badge.setOnClickListener(onClick);
        if (onLongClick != null) {
            badge.setOnLongClickListener(onLongClick);
        }

        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        badgeLp.topMargin = dp(ctx, 8);
        badge.setLayoutParams(badgeLp);

        View folderIcon = new View(ctx) {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Path path = new Path();
            @Override
            protected void onDraw(Canvas c) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(accent);
                float w = getWidth();
                float h = getHeight();
                float r = w * 0.14f;
                path.reset();
                // Compact folder silhouette
                path.moveTo(0f, h * 0.18f + r);
                path.quadTo(0f, h * 0.18f, r, h * 0.18f);
                path.lineTo(w * 0.36f, h * 0.18f);
                path.lineTo(w * 0.46f, h * 0.30f);
                path.lineTo(w - r, h * 0.30f);
                path.quadTo(w, h * 0.30f, w, h * 0.30f + r);
                path.lineTo(w, h * 0.86f - r);
                path.quadTo(w, h * 0.86f, w - r, h * 0.86f);
                path.lineTo(r, h * 0.86f);
                path.quadTo(0f, h * 0.86f, 0f, h * 0.86f - r);
                path.close();
                c.drawPath(path, p);
            }
        };
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(ctx, 16), dp(ctx, 16));
        iconLp.setMarginEnd(dp(ctx, 8));
        folderIcon.setLayoutParams(iconLp);
        badge.addView(folderIcon);

        TextView pathTv = new TextView(ctx);
        pathTv.setText(pathText != null ? pathText : "");
        pathTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        pathTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        pathTv.setTextColor(accent);
        pathTv.setMaxLines(2);
        pathTv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        badge.addView(pathTv);

        row.addView(badge);
        return row;
    }

    public static LinearLayout createSliderRow(
        Context ctx, String title, int min, int max, int current, String unitSuffix,
        boolean isNew, OneUiSlider.OnValueChangeListener listener
    ) {
        return createSliderRow(ctx, title, min, max, 1, current, unitSuffix, isNew, listener);
    }

    public static LinearLayout createSliderRow(
        Context ctx, String title, int min, int max, int step, int current, String unitSuffix,
        boolean isNew, OneUiSlider.OnValueChangeListener listener
    ) {
        final int safeStep = Math.max(1, step);
        final int steps = Math.max(1, (max - min) / safeStep);
        final int clamped = Math.max(min, Math.min(max, current));
        final int currentIdx = Math.max(0, Math.min(steps, Math.round((clamped - min) / (float) safeStep)));
        final int displayVal = min + currentIdx * safeStep;
        final boolean tightUnit = "%".equals(unitSuffix);
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(ctx, 20), dp(ctx, 15), dp(ctx, 20), dp(ctx, 12));

        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleRow = new LinearLayout(ctx);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(title);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvTitle.setTextColor(textPrimary(ctx));
        titleRow.addView(tvTitle);
        if (isNew) {
            titleRow.addView(createTealDot(ctx));
        }

        final TextView tvVal = new TextView(ctx);
        tvVal.setText(tightUnit ? (displayVal + unitSuffix) : (displayVal + " " + unitSuffix));
        tvVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvVal.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvVal.setTextColor(getAccentColor(ctx));

        top.addView(titleRow);
        top.addView(tvVal);
        wrap.addView(top);

        OneUiSlider slider = new OneUiSlider(ctx, 0, steps, currentIdx);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        sLp.setMargins(0, dp(ctx, 8), 0, 0);
        slider.setLayoutParams(sLp);
        slider.setOnValueChangeListener(idx -> {
            int val = min + idx * safeStep;
            tvVal.setText(tightUnit ? (val + unitSuffix) : (val + " " + unitSuffix));
            if (listener != null) listener.onChanged(val);
        });
        wrap.addView(slider);
        return wrap;
    }

    /** Fixed-brand Telegram-style rounded squircle badge with subtle gradient (never Material You tinted). */
    public static class VortexSquircleBadge extends View {
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final Path path = new Path();
        private Shader grad;

        public VortexSquircleBadge(Context ctx) {
            super(ctx);
            fgPaint.setColor(Color.WHITE);
            fgPaint.setStyle(Paint.Style.STROKE);
            fgPaint.setStrokeCap(Paint.Cap.ROUND);
            fgPaint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w > 0 && h > 0) {
                grad = new LinearGradient(
                    0f, 0f, w, h,
                    new int[] { 0xFF28B5FF, 0xFF0088E8 },
                    null,
                    Shader.TileMode.CLAMP
                );
                bgPaint.setShader(grad);
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float r = w * 0.328f;
            rect.set(0f, 0f, w, h);
            canvas.drawRoundRect(rect, r, r, bgPaint);

            // Clean geometric Vortex 'V' mark inside squircle (scales cleanly at 28dp, 36dp, 56dp)
            fgPaint.setStrokeWidth(Math.max(dpf(getContext(), 2.0f), w * 0.089f));
            path.reset();
            path.moveTo(w * 0.28f, h * 0.30f);
            path.lineTo(w * 0.50f, h * 0.71f);
            path.lineTo(w * 0.72f, h * 0.30f);
            canvas.drawPath(path, fgPaint);
        }
    }

    public static View createVortexSquircleIcon(Context ctx, int sizeDp, int marginEndDp) {
        VortexSquircleBadge badge = new VortexSquircleBadge(ctx);
        int size = dp(ctx, sizeDp);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.setMarginEnd(dp(ctx, marginEndDp));
        badge.setLayoutParams(lp);
        return badge;
    }

    public static CharSequence titleWithOptionalDot(String title, boolean isNew) {
        if (!isNew) return title;
        String full = title + "  \u2022";
        SpannableString ss = new SpannableString(full);
        int dotIdx = full.length() - 1;
        ss.setSpan(new ForegroundColorSpan(TEAL_DOT_COLOR), dotIdx, full.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        ss.setSpan(new RelativeSizeSpan(1.25f), dotIdx, full.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return ss;
    }
}
