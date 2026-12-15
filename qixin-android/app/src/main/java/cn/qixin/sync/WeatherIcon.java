package cn.qixin.sync;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/** Same vector drawing for the animated sky, timeline, week and launcher frames. */
final class WeatherIcon extends View {
    private final int code;
    private final boolean day;
    private final Appearance style;
    private final boolean animate;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    WeatherIcon(MainActivity app, WeatherForecast.Hour hour, boolean animated) {
        this(app, hour.code, hour.day, animated);
    }

    WeatherIcon(MainActivity app, int code, boolean day, boolean animated) {
        super(app);
        this.code = code;
        this.day = day;
        style = app.look;
        animate = animated && style.animate();
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onDraw(Canvas c) {
        float size = Math.min(getWidth(), getHeight());
        float phase = animate ? (SystemClock.uptimeMillis() % 4800L) / 4800f : .125f;
        draw(c, paint, (getWidth()-size)/2, (getHeight()-size)/2, size, code, day, style.dark, phase);
        if (animate && isShown() && getWindowVisibility() == VISIBLE) postInvalidateDelayed(50);
    }

    private static void fill(Paint p, int color) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
    }

    private static void stroke(Paint p, int color, float width) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(color);
        p.setStrokeWidth(width);
    }

    static void draw(Canvas c, Paint p, float left, float top, float size, int code, boolean day, boolean dark, float phase) {
        c.save();
        c.translate(left, top);
        c.scale(size/100, size/100);
        float sway = (float)Math.sin(phase*2*Math.PI);
        boolean clear = code == 0;
        boolean fog = code == 45 || code == 48;
        boolean snow = WeatherForecast.snowy(code);
        boolean storm = code >= 95;
        boolean wet = code >= 51;
        if (code < 0) {
            stroke(p, 0xff87a0ae, 6);
            c.drawLine(29,50,71,50,p);
            c.restore();
            return;
        }
        if (code <= 2 || code >= 80 && code <= 86) {
            c.save();
            c.translate(clear ? 50 : 62, (clear ? 50 : 34) + sway*2);
            float scale = clear ? 1 : .70f;
            c.scale(scale, scale);
            if (day) {
                fill(p, 0x28ffbd38);
                c.drawCircle(0,0,36+sway*2,p);
                c.rotate(phase*36);
                stroke(p, 0xffefa331, 4.8f);
                for (int i=0; i<10; i++) {
                    c.drawLine(0,-35,0,-43-sway*2,p);
                    c.rotate(36);
                }
                fill(p,0xffffffff);
                p.setShader(new LinearGradient(0,-28,0,28,0xffffe788,0xffff942c,Shader.TileMode.CLAMP));
                c.drawCircle(0,0,28,p);
                p.setShader(null);
            } else {
                Path moon = new Path();
                moon.moveTo(5,-34);
                moon.cubicTo(-49,-30,-41,44,9,32);
                moon.quadTo(27,28,34,10);
                moon.cubicTo(6,21,-12,-14,5,-34);
                fill(p,dark ? 0xffffdf9b : 0xffe5a142);
                c.drawPath(moon,p);
                stroke(p,dark ? 0xffffebbd : 0xffd59031,4);
                c.drawLine(21,-28,21,-14,p);
                c.drawLine(14,-21,28,-21,p);
            }
            c.restore();
        }
        if (!clear) {
            c.save();
            c.translate(sway*4, wet ? -10 : fog ? -4 : code <= 2 ? 9 : 0);
            Path cloud = new Path();
            cloud.moveTo(24,71);
            cloud.cubicTo(2,71,2,40,23,39);
            cloud.cubicTo(28,10,67,11,72,39);
            cloud.cubicTo(97,36,99,71,76,71);
            cloud.close();
            fill(p,0xffffffff);
            p.setShader(new LinearGradient(0,18,0,71,storm ? 0xffb3c1db : dark ? 0xffeefaff : 0xffdcecf7,
                    storm ? 0xff596788 : dark ? 0xff91b4d2 : 0xff769bbb,Shader.TileMode.CLAMP));
            c.drawPath(cloud,p);
            p.setShader(null);
            c.restore();
        }
        int blue = dark ? 0xff8cdaff : 0xff207cb8;
        if (fog) {
            stroke(p,dark ? 0xffb6cedd : 0xff6b899b,5);
            c.drawLine(13-sway*5,75,76-sway*5,75,p);
            c.drawLine(28+sway*7,86,89+sway*7,86,p);
        } else if (storm) {
            fill(p, sway>0.65f ? 0xffffdf54 : 0xffffa52e);
            Path bolt = new Path();
            bolt.moveTo(49,47); bolt.lineTo(68,47); bolt.lineTo(54,66); bolt.lineTo(65,66);
            bolt.lineTo(35,97); bolt.lineTo(43,73); bolt.lineTo(31,73); bolt.close();
            c.drawPath(bolt,p);
        } else if (wet) {
            for (int i=0; i<3; i++) {
                float t = (phase*(snow ? 2 : 4) + i*.43f)%1;
                float x = 29+22*i + (snow ? sway*4 : -t*5);
                float y = 67 + 21*t;
                stroke(p,blue,snow ? 3.2f : 5f);
                p.setAlpha((int)(120+135*Math.sin(t*Math.PI)));
                if (snow) {
                    c.save();
                    c.rotate(phase*120,x,y);
                    for (int j=0; j<3; j++) { c.drawLine(x,y-7,x,y+7,p); c.rotate(60,x,y); }
                    c.restore();
                } else c.drawLine(x,y-2,x-4,y+7,p);
            }
        }
        p.setAlpha(255);
        c.restore();
    }
}
