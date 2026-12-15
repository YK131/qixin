package cn.qixin.sync;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;

import static cn.qixin.sync.WeatherForecast.*;

final class WeatherWidget {
    final WeatherForecast forecast;
    final Bitmap[] frames;
    private final Appearance style;

    WeatherWidget(WeatherForecast forecast, Appearance style) {
        this.forecast = forecast;
        this.style = style;
        // Reuse one small set of frames across all launcher size variants.
        frames = new Bitmap[forecast != null && style.animate() ? 16 : 1];
        if (forecast == null) return;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int i=0; i<frames.length; i++) {
            frames[i] = Bitmap.createBitmap(72,72,Bitmap.Config.ARGB_8888);
            WeatherIcon.draw(new Canvas(frames[i]),p,0,0,72,forecast.now.code,forecast.now.day,
                    style.dark,frames.length == 1 ? .125f : i/(float)frames.length);
        }
    }

    Bitmap plot(int start, int count, int width, int height) {
        float scale = Math.min(2f, 700f/width);
        Bitmap bitmap = Bitmap.createBitmap(Math.round(width*scale),Math.round(height*scale),Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.scale(scale,scale);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float dx = (float)width/count;
        float[] y = HourlyChart.coordinates(forecast.hours,start,count,22,height-17);
        HourlyChart.curve(canvas,p,y,dx,height-10, .8f,style);
        p.setTextAlign(Paint.Align.CENTER);
        for (int i=0; i<count; i++) {
            Hour hour = forecast.hours.get(start+i);
            float x = (i+.5f)*dx;
            p.setTextSize(12);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setColor(snowy(hour.code) ? (style.dark ? 0xff97d6ff : 0xff18548c) : style.ink);
            canvas.drawText(degrees(hour.temp),x,y[i]-6,p);
            p.setTextSize(11);
            p.setTypeface(Typeface.DEFAULT);
            p.setColor(style.muted);
            canvas.drawText(hour.time.getHour()+"时",x,height-1,p);
        }
        return bitmap;
    }
}
