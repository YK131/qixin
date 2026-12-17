package cn.qixin.sync;

import android.content.Context;
import android.graphics.*;
import android.hardware.*;
import android.view.*;
import android.widget.*;
import java.util.Locale;
import static java.lang.Math.*;
import static cn.qixin.sync.GlowForecast.*;

final class GlowViews {
    static void chart(MainActivity app,LinearLayout parent,Event e) {
        LinearLayout card=app.card(parent);
        String time=e.peak.format(Course.CLOCK);
        app.title(card,e.score>=10?"高峰约 "+time+"  ·  "+(e.start.equals(e.end)?"短时窗口":java.time.Duration.between(e.start,e.end).toMinutes()+" 分钟"):"霞光条件偏弱");
        TextView detail=new TextView(app);
        detail.setGravity(Gravity.CENTER);
        detail.setTextColor(app.look.accent); app.look.text(detail,14,true);
        View plot=new View(app) {
            final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            final Path path=new Path();
            int index=12+(int)java.time.Duration.between(e.at,e.peak).toMinutes()/5;
            float x(int i){return app.dp(19)+(getWidth()-app.dp(38))*i/24f;}
            float y(int i){return app.dp(100)-app.dp(90)*e.curve[i]/100f;}
            void describe() {
                String text=e.at.plusMinutes((index-12)*5L).format(Course.CLOCK)+"    "+e.curve[index]+" 分";
                if(!text.contentEquals(detail.getText())) detail.setText(text);
            }
            @Override protected void onAttachedToWindow() {super.onAttachedToWindow();describe();}
            @Override protected void onDraw(Canvas c) {
                p.setTextSize(app.dp(11)); p.setTextAlign(Paint.Align.CENTER);
                p.setColor(app.look.muted);
                for(int i=0;i<25;i+=6) c.drawText(e.at.plusMinutes((i-12)*5L).format(Course.CLOCK),x(i),app.dp(123),p);
                p.setColor(app.look.stroke);
                for(int i=0;i<=4;i++) {
                    float y=app.dp(100)-app.dp(90)*i/4f;
                    c.drawLine(x(0),y,x(24),y,p);
                }
                path.reset();
                for(int i=0;i<25;i++) { if(i==0) path.moveTo(x(i),y(i)); else path.lineTo(x(i),y(i)); }
                p.setStrokeWidth(app.dp(2)); p.setStyle(Paint.Style.STROKE); p.setColor(app.look.dark?0xffffbf81:0xffc15535);
                c.drawPath(path,p);p.setStyle(Paint.Style.FILL);
                path.lineTo(x(24),app.dp(100));path.lineTo(x(0),app.dp(100));path.close();
                p.setShader(new LinearGradient(0,0,0,app.dp(100),0xbcff9a50,0x16ff8255,Shader.TileMode.CLAMP));
                c.drawPath(path,p);p.setShader(null);
                p.setColor(app.look.accent);c.drawLine(x(index),app.dp(6),x(index),app.dp(101),p);
                c.drawCircle(x(index),y(index),app.dp(5),p);
            }
            @Override public boolean onTouchEvent(MotionEvent m) {
                int action=m.getAction();
                getParent().requestDisallowInterceptTouchEvent(action!=MotionEvent.ACTION_UP && action!=MotionEvent.ACTION_CANCEL);
                index=max(0,min(24,round((m.getX()-x(0))*24/(x(24)-x(0)))));
                describe();
                if(action==MotionEvent.ACTION_UP) performClick();
                invalidate();return true;
            }
        };
        plot.setContentDescription("日出或日落前后一小时观赏趋势，拖动查看");
        card.addView(plot,new LinearLayout.LayoutParams(-1,app.dp(132)));
        card.addView(detail,new LinearLayout.LayoutParams(-1,app.dp(28)));
        app.label(card,"拖动查看每 5 分钟的估算值 · 基于小时预报和太阳高度",12,app.look.muted);
    }

    static class Compass extends TextView implements SensorEventListener {
        final SensorManager manager;
        final Sensor sensor;
        final double target,declination;
        final float[] matrix=new float[9],adjusted=new float[9],angles=new float[3];
        int last=999;
        Compass(MainActivity app,GlowForecast forecast,Event event) {
            super(app);
            target=event.target();
            declination=new GeomagneticField((float)forecast.lat,(float)forecast.lon,0,System.currentTimeMillis()).getDeclination();
            manager=app.getSystemService(SensorManager.class);
            sensor=manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
            setTextColor(app.look.accent);app.look.text(this,15,true);
            setGravity(Gravity.CENTER);setMinHeight(app.dp(52));setBackground(app.background(app.look.soft,14));
            setText("目标 "+event.direction()+" · 请平放手机");
        }
        @Override public void onVisibilityAggregated(boolean visible) {
            super.onVisibilityAggregated(visible);
            if(manager==null) return;
            if(!visible) manager.unregisterListener(this);
            else if(sensor==null || !manager.registerListener(this,sensor,SensorManager.SENSOR_DELAY_UI))
                setText("无方向传感器 · 请朝向真北 "+round(target)+"°");
        }
        @Override protected void onDetachedFromWindow() {manager.unregisterListener(this);super.onDetachedFromWindow();}
        @Override public void onAccuracyChanged(Sensor s,int accuracy) {}
        @Override public void onSensorChanged(SensorEvent e) {
            if(getDisplay()==null) return;
            SensorManager.getRotationMatrixFromVector(matrix,e.values);
            int rotation=getDisplay().getRotation();
            int[] axis={1,2,129,130};
            SensorManager.remapCoordinateSystem(matrix,axis[rotation],axis[(rotation+1)%4],adjusted);
            SensorManager.getOrientation(adjusted,angles);
            int delta=(int)round((target-toDegrees(angles[0])-declination+540)%360-180);
            if(last==delta) return;
            last=delta;
            setText("目标 "+round(target)+"°   "+(abs(delta)<5?"↑ 已对准":(delta<0?"← 左转 ":"右转 → ")+abs(delta)+"°"));
        }
    }

    static void history(MainActivity app) {
        org.json.JSONArray rows=DesktopData.array(DesktopData.tools(app).getString("glow-log","[]"));
        GlowLog.Stats stats=new GlowLog.Stats(rows,GlowLog.location(DesktopData.tools(app)));
        String report="当前地点共 "+stats.count+" 组近时卫星对照";
        if(stats.count>0) report+="，亮区与云层估算平均相差 "+round(100*stats.absolute/stats.count)+" 个百分点";
        report+=(stats.count<5 ? "，满 5 组后用于修正云层偏差。" : "，已用于修正云层偏差。")+"这不能衡量霞光命中率。";
        StringBuilder text=new StringBuilder();
        int count=0;
        for(int i=rows.length()-1;i>=0;i--) {
            org.json.JSONObject row=rows.optJSONObject(i);
            if(row==null) continue;
            if(row.optDouble("sat",0)<0) count++;
            text.append(row.optString("place")).append("  ").append(row.optString("type")).append("  ")
                    .append(row.optInt("score")).append(" 分\n").append(row.optString("peak").replace('T',' '))
                    .append("  ·  高云 ").append(round(row.optDouble("high")*100)).append("%\n\n");
        }
        new LakeDialog.Builder(app).setTitle("霞光预报记录").setMessage("最近 "+rows.length()+" 场预报，含 "+count
                +" 次卫星修正。仅保存在本机，每场保留日出日落前的最后一次计算。\n"+report+"\n\n"+text)
                .setPositiveButton("关闭",null).setNegativeButton("清空记录",(d,i)->DesktopData.tools(app).edit().remove("glow-log").apply()).show();
    }

    static String num(double n,String suffix){return Double.isFinite(n)?String.format(Locale.CHINA,"%.2f",n)+suffix:"—";}
}
