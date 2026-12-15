package cn.qixin.sync;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.function.IntConsumer;

final class AppearanceEditor {
    private final MainActivity app;
    private final Appearance draft;
    private final LinearLayout body;
    private final Preview preview;
    private final TextView[] swatches = new TextView[Appearance.NAMES.length];

    AppearanceEditor(MainActivity app) {
        this.app = app;
        draft = new Appearance(app);
        body = app.column();
        preview = new Preview();
    }

    void show() {
        group("显示模式", Appearance.MODES, draft.mode, i -> draft.mode = i);
        caption("主题色");
        LinearLayout palette = app.row(body);
        for (int i = 0; i < swatches.length; i++) {
            int index = i;
            TextView swatch = new TextView(app);
            swatch.setGravity(Gravity.CENTER);
            swatch.setContentDescription(Appearance.NAMES[i]);
            swatch.setFocusable(true);
            swatch.setOnClickListener(v -> {
                draft.theme = index;
                refresh();
            });
            app.look.feedback(swatch);
            swatches[i] = swatch;
            palette.addView(swatch, new LinearLayout.LayoutParams(0, app.dp(64), 1));
        }
        group("正文字体", Appearance.FONTS, draft.font, i -> draft.font = i);
        slider("字号", 90, 130, draft.size, "%", n -> draft.size = n);
        slider("字距", 0, 8, draft.tracking, "%", n -> draft.tracking = n);
        slider("毛玻璃模糊", 0, 100, draft.blur, "%", n -> draft.blur = n);
        slider("卡片不透明度", 55, 100, draft.opacity, "%", n -> draft.opacity = n);
        slider("圆角", 0, 32, draft.radius, " dp", n -> draft.radius = n);
        Switch motion = toggle("页面过渡和按钮回弹", draft.motion);
        Switch haptic = toggle("按钮轻触反馈", draft.haptic);
        Switch widget = toggle("桌面课表跟随应用配色", draft.followWidget);
        app.label(body, "关闭跟随后，桌面课表恢复独立主题。振动和动画受系统设置影响。", 13, app.look.muted);
        refresh();
        new LakeDialog.Builder(app).setTitle("外观与动效").setPreview(preview).setView(body)
                .setNeutralButton("恢复默认", (d, w) -> {
                    draft.reset(app);
                    app.applyAppearance(draft);
                }).setNegativeButton("取消", null).setPositiveButton("应用", (d, w) -> {
                    draft.motion = motion.isChecked();
                    draft.haptic = haptic.isChecked();
                    draft.followWidget = widget.isChecked();
                    app.applyAppearance(draft);
                }).show();
    }

    private void refresh() {
        draft.palette(app);
        for (int i = 0; i < swatches.length; i++) {
            TextView swatch = swatches[i];
            if (swatch == null) continue;
            boolean selected = i == draft.theme;
            int color = draft.dark ? Appearance.LIGHTS[i] : Appearance.TONES[i];
            android.graphics.drawable.GradientDrawable dot = LakeUi.tile(app, color,
                    selected ? app.look.ink : 0, 18);
            dot.setSize(app.dp(29), app.dp(29));
            swatch.setCompoundDrawablesWithIntrinsicBounds(null, dot, null, null);
            swatch.setCompoundDrawablePadding(app.dp(4));
            swatch.setText(Appearance.NAMES[i]);
            swatch.setTextSize(12);
            swatch.setSingleLine(true);
            swatch.setAutoSizeTextTypeUniformWithConfiguration(9, 12, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
            swatch.setTextColor(selected ? app.look.accent : app.look.muted);
            swatch.setSelected(selected);
            swatch.setBackground(app.background(selected ? app.look.soft : 0, 14));
        }
        preview.invalidate();
    }

    private TextView caption(String name) {
        TextView caption = app.label(body, name, 14, app.look.ink);
        caption.setPadding(0, app.dp(12), 0, app.dp(3));
        return caption;
    }

    private void group(String title, String[] names, int current, IntConsumer update) {
        RadioGroup group = WidgetStyle.choices(app, body, title, names, current);
        group.setOnCheckedChangeListener((g, id) -> {
            int index = g.indexOfChild(g.findViewById(id));
            if (index >= 0) { update.accept(index); refresh(); }
        });
    }

    private Switch toggle(String name, boolean checked) {
        Switch control = new Switch(app);
        control.setText(name);
        control.setChecked(checked);
        body.addView(control, new LinearLayout.LayoutParams(-1, -2));
        return control;
    }

    private void slider(String name, int low, int high, int initial, String unit, IntConsumer update) {
        TextView value = caption(name + "   " + initial + unit);
        SeekBar slider = new SeekBar(app);
        slider.setContentDescription(name);
        slider.setMin(low);
        slider.setMax(high);
        slider.setProgress(initial);
        body.addView(slider, new LinearLayout.LayoutParams(-1, app.dp(44)));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar v, int n, boolean user) {
                update.accept(n);
                value.setText(name + "   " + n + unit);
                preview.invalidate();
            }
            public void onStartTrackingTouch(SeekBar v) {}
            public void onStopTrackingTouch(SeekBar v) {}
        });
    }

    private final class Preview extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final RectF box = new RectF();
        private final Path clip = new Path();
        private final Bitmap image = app.previewImage();
        private Bitmap blurred;
        private int blur = -1;

        Preview() { super(app); setContentDescription("外观预览"); }

        @Override protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight(), inset = app.dp(18);
            box.set(inset, app.dp(4), w - inset, h - app.dp(6));
            clip.reset();
            float radius = app.dp(draft.radius);
            clip.addRoundRect(box, radius, radius, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(clip);
            canvas.drawColor(draft.page);
            if (image != null) {
                if (blur != draft.blur) {
                    blur = draft.blur;
                    int width = Math.max(6, Math.round(380f / (1 + blur * blur / 245f)));
                    blurred = blur == 0 ? image : Bitmap.createScaledBitmap(image, width,
                            Math.max(1, width * image.getHeight() / image.getWidth()), true);
                }
                int band = Math.max(1, Math.min(blurred.getHeight(), Math.round(blurred.getWidth() * box.height() / box.width())));
                int top = (blurred.getHeight() - band) / 2;
                paint.setAlpha(draft.dark ? 115 : 200);
                canvas.drawBitmap(blurred, new Rect(0, top, blurred.getWidth(), top + band), box, paint);
            }
            canvas.drawColor(Appearance.alpha(draft.panel, draft.opacity * 255 / 100));
            paint.setColor(draft.ink);
            paint.setTypeface(draft.face(app, true));
            paint.setTextSize(app.dp(20) * draft.size / 100f);
            paint.setLetterSpacing(draft.tracking / 100f);
            canvas.drawText("今日栖居", inset + app.dp(17), app.dp(43), paint);
            paint.setTypeface(draft.face(app, false));
            paint.setTextSize(app.dp(14) * draft.size / 100f);
            paint.setColor(draft.muted);
            canvas.drawText("留一点时间，听见自己。", inset + app.dp(17), app.dp(77), paint);
            paint.setColor(draft.solid);
            float x = box.right - app.dp(32), y = app.dp(32);
            canvas.drawCircle(x, y, app.dp(14), paint);
            paint.setColor(draft.onSolid);
            paint.setStrokeWidth(app.dp(2));
            canvas.drawLine(x - app.dp(6), y, x + app.dp(6), y, paint);
            canvas.drawLine(x, y - app.dp(6), x, y + app.dp(6), paint);
            canvas.restore();
        }
    }
}
