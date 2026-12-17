package cn.qixin.sync;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

import static cn.qixin.sync.WeatherForecast.*;

/** One continuous plot beneath accessible, individually selectable hour columns. */
final class HourlyChart extends LinearLayout {
    private final MainActivity app;
    private final List<Hour> hours;
    private final TextView detail;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float step;
    private final float density;
    private final float[] ys;
    private final int blue;
    private int selected;

    HourlyChart(MainActivity app, WeatherForecast forecast, LinearLayout parent, Runnable open) {
        super(app);
        this.app = app;
        hours = forecast.hours;
        density = getResources().getDisplayMetrics().density;
        step = app.dp(57);
        blue = app.look.dark ? 0xff91d5ff : 0xff226b9b;
        setWillNotDraw(false);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        HorizontalScrollView scroller = new HorizontalScrollView(app);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setOverScrollMode(OVER_SCROLL_NEVER);
        scroller.setLayoutDirection(LAYOUT_DIRECTION_LTR);
        app.homeHeading(parent,hours.size() + " 小时趋势",open != null ? "详情  ›" : "回到首小时",open != null ? open : () -> {
            scroller.scrollTo(0,0);
            select(0);
        });
        parent.addView(scroller, new LayoutParams(-1, app.dp(168)));
        scroller.addView(this, new HorizontalScrollView.LayoutParams(-2, -1));
        detail = app.label(parent, "", 13, app.look.ink);
        detail.setGravity(Gravity.CENTER_VERTICAL);
        detail.setPadding(app.dp(5), app.dp(9), app.dp(5), app.dp(3));
        ys = coordinates(hours, 0, hours.size(), 87*density, 128*density);
        for (int i=0; i<hours.size(); i++) {
            final int index = i;
            View cell = new View(app);
            cell.setContentDescription(description(hours.get(i)));
            cell.setFocusable(true);
            cell.setOnClickListener(v -> select(index));
            addView(cell, new LayoutParams((int)step, -1));
        }
        select(0);
        scroller.setOnScrollChangeListener((v,x,y,oldX,oldY) -> {
            float center = step*(selected+.5f);
            if (center < x || center > x+v.getWidth())
                select(Math.min(hours.size()-1, Math.max(0, (int)((x+v.getWidth()/2f)/step))));
        });
    }

    private String description(Hour h) {
        return date(h.time.toLocalDate()) + " " + h.label() + "  " + condition(h.code) + " " + degrees(h.temp)
                + "  ·  湿度 " + unit(h.humidity,"%") + "\n风速 " + unit(h.wind," km/h")
                + "  ·  降水量 " + mm(h.amount) + (Double.isFinite(h.chance) ? "  ·  " + unit(h.chance, "%") : "")
                + (Double.isFinite(h.gust) ? "\n阵风 " + unit(h.gust," km/h") : "")
                + (Double.isFinite(h.visibility) ? "  ·  能见度 " + unit(h.visibility/1000," km") : "")
                + (h.snowfall>0 ? String.format(java.util.Locale.ROOT,"  ·  降雪 %.1f cm",h.snowfall) : "");
    }

    private void select(int index) {
        getChildAt(selected).setSelected(false);
        selected = index;
        getChildAt(index).setSelected(true);
        detail.setText(description(hours.get(index)));
        invalidate();
    }

    static float[] coordinates(List<Hour> hours, int start, int count, float top, float bottom) {
        double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
        for (int i=0; i<count; i++) {
            double t = hours.get(start+i).temp;
            low = Math.min(low,t);
            high = Math.max(high,t);
        }
        float[] result = new float[count];
        double mid = (low+high)/2, range = Math.max(3,high-low);
        for (int i=0; i<count; i++)
            result[i] = (top+bottom)/2 - (float)((hours.get(start+i).temp-mid)/range)*(bottom-top);
        return result;
    }

    static void curve(Canvas c, Paint p, float[] y, float step, float bottom, float scale, Appearance look) {
        Path path = new Path();
        path.moveTo(step/2, y[0]);
        for (int i=1; i<y.length; i++) {
            float x = i*step;
            path.cubicTo(x, y[i-1], x, y[i], x+step/2, y[i]);
        }
        p.setColor(look.accent);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(scale*2.2f);
        c.drawPath(path,p);
        path.lineTo((y.length-.5f)*step,bottom);
        path.lineTo(step/2,bottom);
        path.close();
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0,bottom-58*scale,0,bottom, Appearance.alpha(look.accent,70),
                Appearance.alpha(look.accent,0), Shader.TileMode.CLAMP));
        c.drawPath(path,p);
        p.setShader(null);
        for (int i=0; i<y.length; i++) {
            p.setColor(look.accent);
            c.drawCircle((i+.5f)*step,y[i],3.8f*scale,p);
            p.setColor(look.panel);
            c.drawCircle((i+.5f)*step,y[i],2f*scale,p);
        }
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        float d = density;
        Appearance look = app.look;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(look.soft);
        c.drawRoundRect(selected*step+d,2*d,(selected+1)*step-d,166*d,14*d,14*d,paint);
        curve(c,paint,ys,step,143*d,d,look);
        paint.setTextAlign(Paint.Align.CENTER);
        int first = Math.max(0,(int)(c.getClipBounds().left/step));
        int end = Math.min(hours.size(),(int)(c.getClipBounds().right/step)+1);
        for (int i=first; i<end; i++) {
            float x = (i+.5f)*step;
            Hour hour = hours.get(i);
            boolean snow = snowy(hour.code);
            boolean midnight = hour.time.getHour() == 0 && i != 0;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(midnight || selected == i ? look.accent : look.muted);
            paint.setTypeface(selected == i ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            paint.setTextSize(12*d);
            c.drawText(midnight ? hour.time.getDayOfMonth()+"日 0时" : hour.label(),x,21*d,paint);
            WeatherIcon.draw(c,paint,x-15*d,26*d,30*d,hour.code,hour.day,look.dark,.15f);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(snow ? blue : look.ink);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextSize(15*d);
            c.drawText(degrees(hour.temp),x,ys[i]-9*d,paint);
            paint.setColor(blue);
            paint.setTypeface(snow ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            paint.setTextSize(12*d);
            c.drawText((snow ? "雪 " : "") + hour.rain(),x,156*d,paint);
        }
    }
}
