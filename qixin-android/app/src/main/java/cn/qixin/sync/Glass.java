package cn.qixin.sync;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.widget.LinearLayout;

import java.io.InputStream;

final class Glass {
    private final Bitmap backdrop;
    private final Bitmap blurred;
    private final int[] origin = new int[2];
    private View wallpaper;

    Glass(Context context) {
        Bitmap image = null;
        try (InputStream input = context.getAssets().open("lake_dawn.png")) {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = 2;
            image = BitmapFactory.decodeStream(input, null, options);
        } catch (Exception ignored) {}
        backdrop = image;
        blurred = image == null ? null : Bitmap.createScaledBitmap(image, 28, 42, true);
    }

    View wallpaper(Context context) {
        wallpaper = new View(context) {
            private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                canvas.drawColor(0xffe5e7d9);
                if (backdrop != null) canvas.drawBitmap(backdrop, null, crop(backdrop, getWidth(), getHeight()), paint);
            }
        };
        wallpaper.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return wallpaper;
    }

    private RectF crop(Bitmap image, int width, int height) {
        float scale = Math.max(width / (float) image.getWidth(), height / (float) image.getHeight());
        float x = (width - scale * image.getWidth()) / 2;
        float y = (height - scale * image.getHeight()) / 2;
        return new RectF(x, y, width - x, height - y);
    }

    LinearLayout pane(Context context, float radius, boolean strong) {
        return new LinearLayout(context) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            private final Path mask = new Path();
            private final int[] here = new int[2];
            private final RectF surface = new RectF();

            {
                setWillNotDraw(false);
                setOrientation(VERTICAL);
            }

            @Override protected void onDraw(Canvas canvas) {
                surface.set(0.5f, 0.5f, getWidth() - 0.5f, getHeight() - 0.5f);
                mask.reset();
                mask.addRoundRect(surface, radius, radius, Path.Direction.CW);
                int saved = canvas.save();
                canvas.clipPath(mask);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.WHITE);
                if (wallpaper != null && blurred != null && wallpaper.getWidth() > 0) {
                    wallpaper.getLocationInWindow(origin);
                    getLocationInWindow(here);
                    RectF behind = crop(blurred, wallpaper.getWidth(), wallpaper.getHeight());
                    behind.offset(origin[0] - here[0], origin[1] - here[1]);
                    canvas.drawBitmap(blurred, null, behind, paint);
                }
                paint.setShader(new LinearGradient(0, 0, getWidth(), getHeight(),
                        strong ? 0xeafffdf5 : 0xd9fffdf6, strong ? 0xe9e8f0e7 : 0xbbeef1e7,
                        Shader.TileMode.CLAMP));
                canvas.drawRect(surface, paint);
                paint.setShader(null);
                canvas.restoreToCount(saved);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.4f);
                paint.setColor(0xdfffffff);
                canvas.drawRoundRect(surface, radius, radius, paint);
            }
        };
    }
}
