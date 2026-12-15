package cn.qixin.sync;

import android.app.Dialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.IntUnaryOperator;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Shared framing for forms, choices and confirmations. Only the middle pane scrolls. */
class LakeDialog extends Dialog {
    private final MainActivity app;
    private final Builder spec;
    private final Map<Integer, Button> buttons = new LinkedHashMap<>();

    static final class Builder {
        private final MainActivity app;
        private CharSequence title, message;
        private View content, preview;
        private CharSequence[] items;
        private int selected = -1;
        private OnClickListener choose;
        private IntUnaryOperator swatches;
        private final Map<Integer, String> labels = new LinkedHashMap<>();
        private final Map<Integer, OnClickListener> actions = new LinkedHashMap<>();

        Builder(MainActivity app) { this.app = app; }
        Builder setTitle(CharSequence text) { title = text; return this; }
        Builder setMessage(CharSequence text) { message = text; return this; }
        Builder setPreview(View view) { preview = view; return this; }
        Builder setView(View view) { content = view; return this; }

        Builder setSwatches(IntUnaryOperator colors) { swatches = colors; return this; }

        Builder setItems(CharSequence[] values, OnClickListener click) {
            items = values;
            choose = click;
            return this;
        }

        Builder setSingleChoiceItems(CharSequence[] values, int index, OnClickListener click) {
            selected = index;
            return setItems(values, click);
        }

        private Builder action(int id, String text, OnClickListener click) {
            labels.put(id, text);
            actions.put(id, click);
            return this;
        }

        Builder setNegativeButton(String text, OnClickListener click) { return action(BUTTON_NEGATIVE, text, click); }
        Builder setNeutralButton(String text, OnClickListener click) { return action(BUTTON_NEUTRAL, text, click); }
        Builder setPositiveButton(String text, OnClickListener click) { return action(BUTTON_POSITIVE, text, click); }
        LakeDialog create() { return new LakeDialog(this); }
        LakeDialog show() {
            LakeDialog dialog = create();
            dialog.show();
            return dialog;
        }
    }

    LakeDialog(Builder builder) {
        super(builder.app, R.style.LakePanel);
        spec = builder;
        app = builder.app;
        setOwnerActivity(app);
        setTitle(spec.title);
        setCanceledOnTouchOutside(true);
    }

    void setBody(View content) { spec.setView(content); }

    Button getButton(int which) { return buttons.get(which); }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Window window = getWindow();
        window.setLayout(WRAP_CONTENT, WRAP_CONTENT);
        if (!app.look.animate()) window.setWindowAnimations(0);
        window.setBackgroundDrawable(app.background(app.look.panel, app.look.radius));
        window.getDecorView().setClipToOutline(true);
        FrameLayout heading = header();
        LinearLayout panel = new LinearLayout(app) {
            private boolean compact;
            @Override protected void onMeasure(int w, int h) {
                int width = MeasureSpec.getSize(w);
                int height = MeasureSpec.getSize(h);
                boolean shortWindow = height < app.dp(spec.preview == null ? 355 : 490);
                if (compact != shortWindow) {
                    compact = shortWindow;
                    if (spec.preview != null) spec.preview.setVisibility(compact ? View.GONE : View.VISIBLE);
                    heading.getChildAt(0).setVisibility(compact ? View.GONE : View.VISIBLE);
                    TextView title = (TextView) heading.getChildAt(1);
                    title.setMinHeight(app.dp(compact ? 44 : 78));
                    title.setMaxLines(compact ? 1 : 2);
                    title.setTextSize(compact ? 18 : 22);
                    title.setPadding(app.dp(22), app.dp(compact ? 7 : 18), app.dp(22), app.dp(compact ? 6 : 14));
                }
                int margin = app.dp(width < app.dp(360) ? 12 : 18);
                int available = Math.max(1, Math.min(width - 2 * margin, app.dp(510)));
                int limit = Math.max(1, height - Math.min(app.dp(48), height / 12));
                super.onMeasure(MeasureSpec.makeMeasureSpec(available, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST));
            }
        };
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setFocusableInTouchMode(true);
        panel.setBackground(app.background(app.look.panel, app.look.radius));
        panel.setClipToOutline(true);
        panel.addView(heading, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        if (spec.preview != null) panel.addView(spec.preview, new LinearLayout.LayoutParams(MATCH_PARENT, app.dp(106)));
        panel.addView(body(), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, 1));
        if (spec.labels.isEmpty() && spec.items != null) spec.setNegativeButton("取消", null);
        if (!spec.labels.isEmpty()) panel.addView(footer(), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        setContentView(panel);
        panel.requestFocus();
    }

    private FrameLayout header() {
        FrameLayout header = new FrameLayout(app);
        GradientDrawable wash = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{app.look.soft, app.look.panel});
        float radius = app.dp(app.look.radius);
        wash.setCornerRadii(new float[]{radius, radius, radius, radius, 0, 0, 0, 0});
        header.setBackground(wash);
        ImageView scene = new ImageView(app);
        scene.setImageResource(R.drawable.lake_hills);
        scene.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(scene, new FrameLayout.LayoutParams(app.dp(164), app.dp(78), Gravity.TOP | Gravity.END));
        TextView title = new TextView(app);
        title.setText(withDetail(spec.title));
        title.setTextColor(app.look.ink);
        title.setTextSize(22);
        title.setTypeface(app.look.font == 0 ? app.getResources().getFont(R.font.lake_title)
                : app.look.face(app, true));
        title.setLetterSpacing(.02f + app.look.tracking / 100f);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setPadding(app.dp(22), app.dp(18), app.dp(22), app.dp(14));
        title.setMinHeight(app.dp(78));
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setLineSpacing(app.dp(3), 1f);
        if (android.os.Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        header.addView(title, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        header.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            boolean longTitle = title.getPaint().measureText(spec.title.toString()) > r - l - app.dp(166);
            scene.setAlpha(longTitle ? .18f : app.look.dark ? .70f : 1f);
        });
        return header;
    }

    private CharSequence withDetail(CharSequence value) {
        int split = TextUtils.indexOf(value, '\n');
        if (split < 0) return value;
        SpannableString text = new SpannableString(value);
        text.setSpan(new android.text.style.TypefaceSpan("sans-serif"), split + 1, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new RelativeSizeSpan(.76f), split + 1, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new ForegroundColorSpan(app.look.muted), split + 1, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }

    private View body() {
        if (spec.items != null) return options();
        View view = spec.content;
        if (view instanceof EditText) {
            LakeUi.input(app, (EditText) view);
            LinearLayout box = app.column();
            box.addView(view, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            view = box;
        } else if (view == null) {
            LinearLayout box = app.column();
            TextView text = app.label(box, spec.message, 16, app.look.ink);
            text.setPadding(0, app.dp(6), 0, app.dp(6));
            text.setTextIsSelectable(true);
            view = box;
        }
        ScrollView scroll;
        if (view instanceof ScrollView) {
            scroll = (ScrollView) view;
            view = scroll.getChildAt(0);
        } else if (view.findViewById(android.R.id.list) != null) {
            // The searchable AI model list already manages its own scrolling.
            LakeUi.form(app, view);
            return view;
        } else {
            scroll = new ScrollView(app);
            scroll.addView(view, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }
        view.setPadding(app.dp(20), app.dp(2), app.dp(20), app.dp(12));
        LakeUi.form(app, view);
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        scroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(app.dp(8));
        return scroll;
    }

    private ListView options() {
        ListView list = new ListView(app);
        list.setId(android.R.id.list);
        list.setPadding(app.dp(18), app.dp(2), app.dp(18), app.dp(10));
        list.setDivider(new ColorDrawable(Color.TRANSPARENT));
        list.setDividerHeight(app.dp(6));
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        list.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return spec.items.length; }
            @Override public CharSequence getItem(int i) { return spec.items[i]; }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View recycled, ViewGroup parent) {
                TextView row = recycled == null ? new TextView(app) : (TextView) recycled;
                row.setText(withDetail(getItem(i)));
                LakeUi.option(app, row, i == spec.selected);
                if (spec.swatches != null) {
                    int color = spec.swatches.applyAsInt(i);
                    GradientDrawable dot = LakeUi.tile(app, color, 0x250d4233, 10);
                    dot.setSize(app.dp(20), app.dp(20));
                    row.setCompoundDrawablesRelativeWithIntrinsicBounds(dot, null, row.getCompoundDrawablesRelative()[2], null);
                }
                return row;
            }
        });
        if (spec.selected >= 0) {
            list.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
            list.setItemChecked(spec.selected, true);
            list.setSelection(spec.selected);
        }
        list.setOnItemClickListener((parent, row, position, id) -> dispatch(spec.choose, position));
        return list;
    }

    private void dispatch(DialogInterface.OnClickListener click, int which) {
        if (click != null) click.onClick(this, which);
        dismiss();
    }

    private LinearLayout footer() {
        LinearLayout bar = new LinearLayout(app) {
            @Override protected void onMeasure(int w, int h) {
                int available = MeasureSpec.getSize(w) - app.dp(40 + 8 * (getChildCount() - 1));
                int total = 0;
                for (Button b : buttons.values()) total += wanted(b);
                boolean stack = total > available && getChildCount() > 1 && MeasureSpec.getSize(h) >= app.dp(350);
                setOrientation(stack ? VERTICAL : HORIZONTAL);
                int index = 0;
                for (Button b : buttons.values()) {
                    LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) b.getLayoutParams();
                    lp.width = stack ? MATCH_PARENT : total > available ? 0 : wanted(b);
                    lp.weight = stack ? 0 : 1;
                    lp.topMargin = stack && index > 0 ? app.dp(6) : 0;
                    lp.leftMargin = !stack && index > 0 ? app.dp(8) : 0;
                    index++;
                }
                super.onMeasure(w, h);
            }

            private int wanted(Button b) {
                return (int) Math.ceil(b.getPaint().measureText(b.getText().toString())) + app.dp(20);
            }
        };
        bar.setPadding(app.dp(20), app.dp(10), app.dp(20), app.dp(18));
        for (int which : new int[]{BUTTON_NEUTRAL, BUTTON_NEGATIVE, BUTTON_POSITIVE}) {
            String label = spec.labels.get(which);
            if (label == null) continue;
            Button button = new Button(app);
            button.setText(label);
            boolean danger = label.startsWith("删除") || label.startsWith("清除") || label.equals("移除") || label.equals("确认停课");
            LakeUi.button(app, button, which == BUTTON_POSITIVE, danger);
            button.setOnClickListener(v -> dispatch(spec.actions.get(which), which));
            bar.addView(button, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
            buttons.put(which, button);
        }
        return bar;
    }
}
