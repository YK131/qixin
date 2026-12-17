package cn.qixin.sync;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

import java.util.Random;

/** Lake, horizon and scattered cirrus, drawn in local card coordinates. */
final class GlowArt extends View {
    private final boolean dawn,animate,muted;
    private final float drift;
    private final int clouds;
    private final long created=android.os.SystemClock.uptimeMillis();
    private final int radius;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path();

    GlowArt(MainActivity app,GlowForecast.Event event,boolean detail) {
        super(app);
        dawn=event.dawn;
        animate=detail && app.look.animate();
        muted=event.score<30;
        clouds=event.sky==null ? 0 : (int)(76*event.coverage);
        double wind=event.air.speed[4];
        drift=Double.isFinite(wind) ? (float)Math.min(.12,.02+wind/2500) : .04f;
        radius=app.dp(app.look.radius);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onDraw(Canvas c) {
        float w=getWidth(), h=getHeight(), sun=.78f*w, horizon=.73f*h;
        if (w==0 || h==0) return;
        double phase=animate ? (android.os.SystemClock.uptimeMillis()-created)*Math.PI/12000 : 0;
        float motion=(float)Math.sin(phase);
        float sunY=h*(.61f+(dawn?-.15f:.15f)*motion);
        c.save();
        shape.reset();
        shape.addRoundRect(0,0,w,h,radius,radius,Path.Direction.CW);
        c.clipPath(shape);
        int[] sky = muted ? new int[]{0xff444c71,0xff787f9a,0xffbb91a0,0xfff8cba8} : dawn ? new int[]{0xff55577f,0xffb17797,0xffffae86,0xffffdfab}
                : new int[]{0xff423763,0xffa64466,0xfffa7148,0xffffcb65};
        p.setShader(new LinearGradient(0,0,0,horizon,sky,new float[]{0,.43f,.76f,1},Shader.TileMode.CLAMP));
        c.drawRect(0,0,w,h,p);
        p.setShader(new RadialGradient(sun,sunY,h*.65f,muted?0x66ffd390:0xffffd390,0x00ffd390,Shader.TileMode.CLAMP));
        c.drawRect(0,0,w,horizon,p);
        p.setShader(null);
        Random r=new Random(812);
        for (int i=0;i<clouds;i++) {
            float x=(r.nextFloat()*1.2f+motion*drift)*w, y=(.03f+.52f*r.nextFloat())*h;
            float len=w*(.03f+.31f*r.nextFloat()), rise=h*.11f*r.nextFloat();
            shape.reset();
            shape.moveTo(x-len,y+rise);
            shape.quadTo(x-len*.33f,y,x,y);
            shape.quadTo(x-len*.4f,y+.065f*h*r.nextFloat(),x-len,y+rise);
            p.setColor(i%3==0 ? 0x46583465 : 0x67ffb38b);
            c.drawPath(shape,p);
        }
        p.setColor(0xfffff4cb);
        c.drawCircle(sun,sunY,Math.min(h*.099f,w*.051f),p);
        p.setShader(new LinearGradient(0,horizon,0,h,muted?0xffac98a8:0xfffa9779,0xff734667,Shader.TileMode.CLAMP));
        c.drawRect(0,horizon,w,h,p);
        p.setShader(null);
        for (int i=0;i<80;i++) {
            float x=sun+(r.nextFloat()-.5f)*w*.12f, y=horizon+r.nextFloat()*h*.27f;
            p.setColor(0x8fffe293);
            c.drawRect(x,y,x+w*.043f*r.nextFloat(),y+.008f*h,p);
        }
        for (int k=0;k<3;k++) {
            shape.reset();
            shape.moveTo(0,horizon);
            for(int i=0;i<=50;i++) {
                float x=i/50f;
                double peak=.10*Math.sin(19*x+k*.83)+.06*Math.sin(30*x+1.2)+r.nextFloat()*.035;
                float y=(float)(.56+k*.065+peak);
                if (x>.62 && x<.9) y=Math.max(y,.725f-2*(x-.78f)*(x-.78f));
                shape.lineTo(x*w,Math.min(y,.73f)*h);
            }
            shape.lineTo(w,horizon);
            shape.close();
            p.setColor(new int[]{0xffbc656c,0xff84445e,0xff432f52}[k]);
            c.drawPath(shape,p);
        }
        p.setColor(0xff372b47);
        shape.reset();
        shape.moveTo(.60f*w,h);
        shape.quadTo(.98f*w,.97f*h,w,.68f*h);
        shape.lineTo(w,h);
        shape.close();
        c.drawPath(shape,p);
        p.setShader(new LinearGradient(0,0,.81f*w,0,new int[]{0xf72d233f,0xda43263e,0x003f2139},
                new float[]{0,.48f,1},Shader.TileMode.CLAMP));
        c.drawRect(0,0,w,h,p);
        p.setShader(null);
        c.restore();
        if(animate && isShown() && getWindowVisibility()==VISIBLE) postInvalidateDelayed(80);
    }

}
