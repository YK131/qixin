package cn.qixin.sync;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Switch;

import static cn.qixin.sync.WeatherForecast.*;

final class WeatherPanel {
    private final MainActivity app;
    private final Appearance look;
    private final String city;
    private final Runnable changeCity, refresh;

    WeatherPanel(MainActivity app, String city, Runnable changeCity, Runnable refresh) {
        this.app = app;
        this.look = app.look;
        this.city = city;
        this.changeCity = changeCity;
        this.refresh = refresh;
    }

    void render(LinearLayout area, WeatherForecast f, boolean home, String state) {
        area.removeAllViews();
        if (f == null) {
            LinearLayout empty = app.card(area);
            app.homeHeading(empty, home ? "本地天气" : city, home ? "查看天气  ›" : "切换城市", home ? refresh : changeCity);
            app.label(empty, home ? city + "  ·  查看逐小时天气与火烧云预报" : state, 14, look.muted);
            if (!home && !state.contains("正在")) app.button(empty,"重新获取",refresh,true);
            if (!home) snowSettings(area);
            return;
        }
        if (!state.isEmpty()) app.label(area, state, 13, look.muted);
        hero(area,f,home);
        LinearLayout snowBanner=!f.snowNotice().isEmpty()?snow(area,f,home):null;
        SevereWeather.render(app,area,f);
        new GlowPanel(app,city,f,refresh).banner(area);
        LinearLayout chart = app.card(area);
        new HourlyChart(app,f,chart,home ? refresh : null);
        if (!home) {
            WeatherCards cards=new WeatherCards(app,area,f);
            cards.rain();
            cards.air();
            cards.solar();
            LinearLayout snowCard=cards.snow();
            if(snowBanner!=null) {
                snowBanner.setFocusable(true);
                snowBanner.setOnClickListener(v->{
                    if(app.page().getParent() instanceof android.widget.ScrollView)
                        ((android.widget.ScrollView)app.page().getParent()).smoothScrollTo(0,area.getTop()+snowCard.getTop()-app.dp(8));
                });
            }
            WeatherSession.show(app,area);
            LinearLayout details = app.card(area);
            app.title(details,"天气详情");
            Day d = f.days.get(0);
            readings(details, new String[]{"相对湿度",f.direction,"海平面气压"},
                    new String[]{unit(f.now.humidity,"%"),unit(f.now.wind," km/h"),unit(f.pressure," hPa")});
            readings(details,new String[]{"日出","日落","全天降水"},
                    new String[]{d.sunrise,d.sunset,mm(d.amount)});
            week(area,f);
            snowSettings(area);
            app.label(area, "数据来自 Open-Meteo · " + f.source + "\n" + f.zone
                    + " 当地时间 · 逐小时数据可能经过插值。降雪提示依据模型预报，不是官方预警。", 12, look.muted);
            app.button(area,"更改天气地点",changeCity,false);
            app.button(area,"返回工具",app.tools()::menu,false);
        }
    }

    private void snowSettings(LinearLayout area) {
        LinearLayout card = app.card(area);
        Switch control = new Switch(app);
        control.setId(R.id.snow_switch);
        control.setText("降雪通知");
        control.setTextColor(look.ink);
        look.text(control,16,true);
        control.setMinHeight(app.dp(44));
        control.setChecked(DesktopData.tools(app).getBoolean(SnowJob.ENABLED,false));
        control.setOnClickListener(v -> SnowJob.toggle(app, control));
        card.addView(control,new LinearLayout.LayoutParams(-1,-2));
        app.label(card,"开启后，系统约每 3 小时联网检查所选坐标。未来 24 小时有雪时，每天最多通知一次。",13,look.muted);
        GlowAlerts.control(app,card);
        SevereWeather.control(app,card);
    }

    private void hero(LinearLayout area, WeatherForecast f, boolean home) {
        boolean night = !f.now.day || look.dark;
        int ink = night ? 0xfff4faff : 0xff12384b;
        int dim = night ? 0xffd3e5f7 : 0xff32586d;
        FrameLayout box = new FrameLayout(app);
        int top = night ? 0xff1b304e : 0xffb4def5;
        int bottom = night ? 0xff486689 : 0xffedf7fb;
        if (snowy(f.now.code)) top = night ? 0xff223f63 : 0xffc9def1;
        GradientDrawable sky = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{top,bottom});
        sky.setCornerRadius(app.dp(look.radius));
        box.setBackground(sky);
        box.setClipToOutline(true);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1,-2);
        size.setMargins(0,app.dp(4),0,app.dp(10));
        area.addView(box,size);
        box.addView(new View(app) {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            final Path ridge = new Path();
            @Override protected void onDraw(Canvas c) {
                int w = getWidth(), h = getHeight();
                int radius = app.dp(look.radius);
                ridge.reset();
                ridge.addRoundRect(0,0,w,h,radius,radius,Path.Direction.CW);
                c.clipPath(ridge);
                boolean animate=look.animate();
                double seconds=animate ? android.os.SystemClock.uptimeMillis()/1000d : 0;
                if (f.now.code>=51) {
                    boolean snow=snowy(f.now.code);
                    p.setStrokeWidth(app.dp(1));
                    if(f.now.code>=95) {
                        float pulse=(float) Math.pow(Math.max(0,Math.cos(seconds*1.12)),22);
                        p.setColor(Appearance.alpha(0xffffedbb, (int)(65+100*pulse)));
                        ridge.reset();ridge.moveTo(.74f*w,.04f*h);ridge.lineTo(.65f*w,.32f*h);
                        ridge.lineTo(.71f*w,.30f*h);ridge.lineTo(.62f*w,.57f*h);
                        ridge.lineTo(.77f*w,.24f*h);ridge.lineTo(.70f*w,.25f*h);ridge.close();
                        c.drawPath(ridge,p);
                    }
                    for (int i=0;i<42;i++) {
                        p.setColor(snow ? 0xceffffff : night ? 0x678ed2ff : 0x55568cb5);
                        float x=w*((i*31%43)/43f);
                        double speed=(snow ? .11 : .72)*(1+.22*(i%4));
                        float y=h*(float)((seconds*speed+(i*17%43)/43d)%1);
                        if (snow) c.drawCircle(x+app.dp(6)*(float)Math.sin(i+seconds*speed*5),y,
                                app.dp(1)*(1+.5f*(i%3)),p);
                        else {
                            x-=y*.18f;
                            c.drawLine(x,y,x+app.dp(2),y-app.dp(11),p);
                            if(i%4==0) {
                                c.drawOval(x-app.dp(1),y-app.dp(3),x+app.dp(2),y+app.dp(3),p);
                                p.setColor(0xaaffffff);
                                c.drawCircle(x,y,app.dp(1),p);
                            }
                        }
                    }
                } else if (!f.now.day && f.now.code<=2) {
                    for (int i=0;i<19;i++) {
                        p.setColor(Appearance.alpha(0xffffffff,(int)(125+73*Math.sin(seconds*1.7+i*2))));
                        c.drawCircle(w*(.38f+.58f*((i*37)%47)/47), h*(.08f+.56f*((i*19)%43)/43),app.dp(1),p);
                    }
                } else if(f.now.day && f.now.code<=1) {
                    float cx=.8f*w,cy=.45f*h,r=h*(.7f+.07f*(float)Math.sin(seconds*1.1));
                    p.setShader(new android.graphics.RadialGradient(cx,cy,r,0xbffff6ac,0x00ffeda0,android.graphics.Shader.TileMode.CLAMP));
                    c.drawCircle(cx,cy,r,p);p.setShader(null);
                } else animate=false;
                if (animate && isShown() && getWindowVisibility()==VISIBLE) postInvalidateDelayed(66);
                for (int i=0; i<3; i++) {
                    p.setColor(night ? 0x35132649 : 0x226193a1);
                    ridge.reset();
                    ridge.moveTo(0,h);
                    ridge.cubicTo(.45f*w,h*(.97f-i*.02f),.6f*w,h*(.97f+i*.06f),w,h*(.51f+i*.16f));
                    ridge.lineTo(w,h);
                    ridge.close();
                    c.drawPath(ridge,p);
                }
            }
        },new FrameLayout.LayoutParams(-1,-1));
        int icon = app.dp(home ? 81 : 105);
        FrameLayout.LayoutParams pos = new FrameLayout.LayoutParams(icon,icon,Gravity.END|Gravity.CENTER_VERTICAL);
        pos.rightMargin=app.dp(12);
        pos.topMargin=app.dp(6);
        box.addView(new WeatherIcon(app,f.now,true),pos);
        LinearLayout info = app.column();
        info.setPadding(app.dp(18),app.dp(4),app.dp(16),app.dp(12));
        box.addView(info,new FrameLayout.LayoutParams(-1,-2));
        LinearLayout bar = app.row(info);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView place = app.label(bar,city + (home ? "" : "  ›"),18,ink);
        look.text(place,18,true);
        place.setSingleLine();
        place.setEllipsize(TextUtils.TruncateAt.END);
        place.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        link(place,home ? refresh : changeCity);
        place.setContentDescription(city + (home ? " 查看天气" : " 更改地点"));
        TextView button = app.label(bar,home ? "天气详情  ›" : "刷新",14,ink);
        link(button,refresh);
        button.setPadding(app.dp(10),0,app.dp(3),0);
        TextView temp = app.label(info, degrees(f.now.temp) + "  " + condition(f.now.code), 28,ink);
        temp.setPadding(0,0,0,0);
        temp.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        fit(temp,home ? 29 : 36);
        temp.setLayoutParams(new LinearLayout.LayoutParams(-1,app.dp(home ? 44 : 55)));
        ((LinearLayout.LayoutParams)temp.getLayoutParams()).rightMargin = icon-app.dp(8);
        Day day = f.days.get(0);
        app.label(info,"体感 " + degrees(f.apparent) + "    " + degrees(day.min) + " ~ " + degrees(day.max),14,ink);
        app.label(info,f.source + "   ·   " + f.now.time.format(STAMP),12,dim);
    }

    private void link(TextView v, Runnable action) {
        v.setMinHeight(app.dp(42));
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setFocusable(true);
        app.look.feedback(v);
        v.setOnClickListener(button -> action.run());
    }

    private LinearLayout snow(LinearLayout area, WeatherForecast f, boolean home) {
        LinearLayout badge = app.row(area);
        badge.setBackground(app.background(look.dark ? 0xff203e5d : 0xffdeedff,20));
        badge.setGravity(Gravity.CENTER_VERTICAL);
        badge.setPadding(app.dp(10),app.dp(6),app.dp(10),app.dp(6));
        ((LinearLayout.LayoutParams)badge.getLayoutParams()).bottomMargin=app.dp(7);
        badge.addView(new WeatherIcon(app,73,true,true),app.dp(42),app.dp(42));
        LinearLayout copy = app.column();
        badge.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
        copy.setPadding(app.dp(9),0,0,0);
        int blue = look.dark ? 0xffcce7ff : 0xff174f82;
        TextView notice = app.label(copy,"降雪提醒  ·  "+f.snowNotice(),14,blue);
        look.text(notice,14,true);
        if (!home) app.label(copy,(f.nextSnow()!=null?"整点预报":"每日预报")+"  ·  查看降雪量与积雪深度  ›",12,blue);
        return badge;
    }

    private void fit(TextView v, int max) {
        v.setSingleLine();
        v.setHorizontallyScrolling(false);
        v.setAutoSizeTextTypeUniformWithConfiguration(10,max,1,TypedValue.COMPLEX_UNIT_DIP);
    }

    private void readings(LinearLayout parent, String[] titles, String[] values) {
        LinearLayout row = app.row(parent);
        for (int i=0; i<titles.length; i++) {
            LinearLayout entry = app.column();
            row.addView(entry,new LinearLayout.LayoutParams(0,-2,1));
            TextView title = app.label(entry,titles[i],12,look.muted);
            title.setPadding(0,app.dp(7),0,0);
            fit(title,13);
            TextView value = app.label(entry,values[i],16,look.ink);
            value.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            fit(value,16);
        }
    }

    private void week(LinearLayout area, WeatherForecast f) {
        LinearLayout week = app.card(area);
        app.title(week,f.days.size()+" 日预报 · ECMWF");
        double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
        for (Day day : f.days) {
            min = Math.min(min,day.min);
            max = Math.max(max,day.max);
        }
        final double base = min, range = Math.max(1,max-min);
        for (Day day : f.days) {
            boolean snow = f.snowOn(day.date);
            int color = snow ? (look.dark ? 0xff99d6ff : 0xff18548c) : look.ink;
            LinearLayout row = app.row(week);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(app.dp(5),app.dp(3),app.dp(5),app.dp(3));
            if (snow) row.setBackground(app.background(look.dark ? 0xff213954 : 0xffe2efff,13));
            ((LinearLayout.LayoutParams)row.getLayoutParams()).topMargin=app.dp(4);
            String label = day == f.days.get(0) ? "今天" : day.date.getMonthValue()+"/"+day.date.getDayOfMonth();
            cell(row,label,1.15f,color);
            row.addView(new View(app) {
                final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                @Override protected void onDraw(Canvas c) {
                    WeatherIcon.draw(c,paint,0,0,getWidth(),snow && !snowy(day.code) ? 85 : day.code,true,look.dark,.15f);
                }
            },app.dp(26),app.dp(26));
            cell(row, snow && !snowy(day.code) ? "有雪" : condition(day.code),1.4f,color);
            cell(row,Double.isFinite(day.chance) ? unit(day.chance,"%") : mm(day.amount),1.2f,look.muted);
            cell(row,degrees(day.min),1,look.muted);
            row.addView(new View(app) {
                final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                @Override protected void onDraw(Canvas c) {
                    float h = getHeight()/2f, w = getWidth();
                    p.setColor(look.stroke);
                    c.drawRoundRect(0,0,w,h*2,h,h,p);
                    float a = (float)((day.min-base)/range)*(w-h*2);
                    float b = (float)((day.max-base)/range)*(w-h*2)+h*2;
                    p.setColor(snow ? color : look.accent);
                    c.drawRoundRect(a,0,b,h*2,h,h,p);
                }
            },new LinearLayout.LayoutParams(0,app.dp(6),1.6f));
            cell(row,degrees(day.max),1,color);
        }
    }

    private void cell(LinearLayout row, String text, float weight, int color) {
        TextView label = app.label(row,text,14,color);
        label.setLayoutParams(new LinearLayout.LayoutParams(0,app.dp(35),weight));
        label.setGravity(Gravity.CENTER);
        label.setPadding(0,0,0,0);
        fit(label,14);
    }
}
