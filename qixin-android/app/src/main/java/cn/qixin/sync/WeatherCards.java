package cn.qixin.sync;

import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.time.*;
import static cn.qixin.sync.WeatherForecast.*;
import static cn.qixin.sync.WeatherInsights.*;
import static java.lang.Math.*;

final class WeatherCards {
    private final MainActivity app;
    private final Appearance look;
    private final WeatherForecast f;
    private final LinearLayout parent;
    private final Sun sun;
    WeatherCards(MainActivity app,LinearLayout parent,WeatherForecast f) {
        this.app=app;this.parent=parent;this.f=f;look=app.look;sun=new Sun(f);
    }

    private void metric(LinearLayout row,String caption,String value,int ink) {
        LinearLayout cell=app.column();
        row.addView(cell,new LinearLayout.LayoutParams(0,-2,1));
        app.label(cell,caption,12,look.muted);
        TextView number=app.label(cell,value,17,ink);look.text(number,17,true);
        number.setSingleLine();number.setAutoSizeTextTypeUniformWithConfiguration(10,17,1,android.util.TypedValue.COMPLEX_UNIT_DIP);
    }
    private void heading(LinearLayout card,String label,String tag,int color) {
        LinearLayout row=app.row(card);
        row.setGravity(Gravity.CENTER_VERTICAL);
        app.title(row,label).setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        TextView badge=app.label(row,tag,12,color);
        badge.setBackground(app.background(Appearance.alpha(color,25),12));
        badge.setPadding(app.dp(10),app.dp(4),app.dp(10),app.dp(4));
    }

    void rain() {
        LinearLayout card=app.card(parent);
        int blue=look.dark?0xff96dbff:0xff1c6791;
        class Timeline extends View {
            final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            final TextView headline,detail;
            Rain forecast;
            Timeline() {
                super(app);
                heading(card,"短时降雨","EC 估算",blue);
                headline=app.label(card,"",16,look.ink);look.text(headline,16,true);
                card.addView(this,new LinearLayout.LayoutParams(-1,app.dp(62)));
                detail=app.label(card,"",12,look.muted);
                update();
            }
            void update() {
                LocalDateTime now=LocalDateTime.now(sun.zone);
                boolean old=now.isBefore(f.now.time.minusMinutes(15)) || now.isAfter(f.now.time.plusHours(1));
                if(old) now=f.now.time;
                forecast=new Rain(f,now);
                headline.setText(forecast.headline(now,old));
                String source=forecast.step==15?"15 分钟插值估算":"仅有小时预报";
                String stamp=old?"缓存 "+f.now.time.format(STAMP)+" · ":"";
                detail.setText(stamp+(forecast.amount==null?"请刷新天气后重试":source+" · 每时段降雨量 mm"));
                setVisibility(forecast.amount==null?GONE:VISIBLE);
                invalidate();
            }
            final Runnable clock=new Runnable() {
                public void run() {update();postDelayed(this,60000);}
            };
            @Override protected void onAttachedToWindow(){super.onAttachedToWindow();postDelayed(clock,60000);}
            @Override protected void onDetachedFromWindow(){removeCallbacks(clock);super.onDetachedFromWindow();}
            @Override protected void onDraw(Canvas c) {
                Rain r=forecast;
                if(r.amount==null) return;
                float w=getWidth(),unit=w/r.amount.length,base=app.dp(40);
                double high=.3;
                for(double a:r.amount) high=max(high,a);
                paint.setTextAlign(Paint.Align.CENTER);paint.setTextSize(app.dp(10));
                for(int i=0;i<r.amount.length;i++) {
                    float x=unit*(i+.5f),h=(float)(app.dp(23)*r.amount[i]/high);
                    paint.setColor(Appearance.alpha(blue,40));
                    c.drawRoundRect(x-unit*.42f,base-app.dp(4),x+unit*.42f,base,6,6,paint);
                    if(r.amount[i]>0) {
                        paint.setColor(blue);
                        c.drawRoundRect(x-unit*.42f,base-max(h,app.dp(4)),x+unit*.42f,base,6,6,paint);
                        c.drawText(r.amount[i]<.1?"<0.1":decimal(r.amount[i],""),x,base-h-app.dp(6),paint);
                    }
                    paint.setColor(look.muted);
                    if(r.step==60 || i%2==0) c.drawText(time(r.base.plusMinutes(i*r.step)),max(app.dp(16),x),app.dp(57),paint);
                }
            }
        }
        new Timeline();
    }

    void air() {
        Air a=new Air(f);
        LinearLayout card=app.card(parent);
        int color=!Double.isFinite(a.aqi)?look.muted:a.aqi<=50?look.accent:a.aqi<=100?
                (look.dark?0xffeed57b:0xff87610d):(look.dark?0xffffb499:0xffa7452e);
        heading(card,"空气与防晒",a.quality(),color);
        LinearLayout row=app.row(card);
        metric(row,"美标 AQI",unit(a.aqi,""),color);
        metric(row,"PM2.5",decimal(a.pm," μg/m³"),look.ink);
        metric(row,"紫外线",decimal(a.uv," · "+a.sunRisk()),look.ink);
        if(a.aqi>100 || a.uv>=3) app.label(card,(a.aqi>100?"敏感人群减少户外运动。":"")+
                (a.uv>=3?"外出注意遮阳防晒。":""),13,look.ink);
        app.label(card,"ECMWF CAMS · 模式估算，非地面站实测",12,look.muted);
    }
    LinearLayout snow() {
        Snow s=new Snow(f);
        LinearLayout card=app.card(parent);
        int blue=look.dark?0xffa1d8f8:0xff266895;
        heading(card,"降雪专题",s.hours>0?"下一段降雪":"积雪与雪量",blue);
        app.label(card,s.summary(f),14,look.ink);
        LinearLayout row=app.row(card);
        metric(row,"新增雪量",s.hours>0 && s.known?decimal(s.amount," cm"):"—",blue);
        metric(row,"当前积雪",decimal(s.depth," cm"),look.ink);
        metric(row,"预计持续",s.hours>0?(s.complete?"约 ":"至少 ")+s.hours+" 小时":"—",look.ink);
        if(s.hours>0) app.label(card,"每个整点的雪量计入前一小时，时段为累计范围。",12,look.muted);
        return card;
    }

    void solar() {
        LinearLayout card=app.card(parent);
        heading(card,"日月时光",sun.phaseName()+" · "+round(50*(1-cos(2*PI*sun.phase)))+"%",look.accent);
        boolean valid=sun.rise!=null && sun.set!=null && sun.set.isAfter(sun.rise);
        if(valid) {
            card.addView(new View(app) {
                final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
                final Path curve=new Path();
                @Override protected void onDraw(Canvas c) {
                    float w=getWidth(),x0=app.dp(23),width=w-2*x0,y=app.dp(87),height=app.dp(61);
                    LocalDateTime now=LocalDateTime.now(sun.zone);
                    if(!now.toLocalDate().equals(sun.day)) now=f.now.time;
                    double t=Duration.between(sun.rise,now).getSeconds()/(double)Duration.between(sun.rise,sun.set).getSeconds();
                    p.setColor(look.stroke);p.setStrokeWidth(app.dp(1));c.drawLine(0,y,w,y,p);
                    for(int k=0;k<2;k++) {
                        curve.reset();curve.moveTo(x0,y);
                        double last=k==0?1:GlowForecast.clamp(t);
                        for(int j=1;j<=80;j++) {
                            float u=(float)(j*last/80);
                            curve.lineTo(x0+width*u,y-height*(float)sin(PI*u));
                        }
                        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(app.dp(2));
                        p.setColor(k==0?look.stroke:0xffe8923c);c.drawPath(curve,p);
                        if(k==1 && last>0) {
                            curve.lineTo(x0+width*(float)last,y);curve.close();
                            p.setShader(new LinearGradient(0,y-height,0,y,0x66ffb653,0x01ffc56d,Shader.TileMode.CLAMP));
                            p.setStyle(Paint.Style.FILL);c.drawPath(curve,p);p.setShader(null);
                        }
                    }
                    p.setStyle(Paint.Style.FILL);
                    if(t>=0 && t<=1) {
                        float x=x0+width*(float)t,sy=y-height*(float)sin(PI*t);
                        p.setShader(new RadialGradient(x,sy,app.dp(22),0xaaffb43b,0x00ffc052,Shader.TileMode.CLAMP));
                        c.drawCircle(x,sy,app.dp(22),p);p.setShader(null);p.setColor(0xffffaf37);c.drawCircle(x,sy,app.dp(8),p);
                    }
                    p.setTextAlign(Paint.Align.LEFT);p.setTextSize(app.dp(13));p.setColor(look.ink);
                    c.drawText("日出 "+time(sun.rise),0,app.dp(109),p);p.setTextAlign(Paint.Align.RIGHT);
                    c.drawText("日落 "+time(sun.set),w,app.dp(109),p);
                    p.setTextAlign(Paint.Align.CENTER);p.setColor(look.muted);
                    long minutes=Duration.between(sun.rise,sun.set).toMinutes();
                    c.drawText("昼长 "+minutes/60+"时"+minutes%60+"分",w/2,y-app.dp(8),p);
                    if(isShown() && getWindowVisibility()==VISIBLE) postInvalidateDelayed(60000);
                }
            },new LinearLayout.LayoutParams(-1,app.dp(118)));
        } else app.label(card,"当天缺少完整日出日落时间",14,look.muted);
        LinearLayout row=app.row(card);
        metric(row,"清晨黄金时刻",sun.morning,look.ink);metric(row,"傍晚黄金时刻",sun.evening,look.ink);
        app.label(card,"太阳高度 −4° 至 6° · 月面照亮比例为近似值",12,look.muted);
    }
}
