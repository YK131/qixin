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
import java.io.File;

final class Glass {
    private final Bitmap backdrop;
    private final boolean custom;
    private final Bitmap blurred;
    private final int[] origin = new int[2];
    private View wallpaper;

    Glass(Context context) {
        Bitmap image = BitmapFactory.decodeFile(new File(context.getFilesDir(), "wallpaper.jpg").getPath());
        custom = image != null;
        if (image == null) try (InputStream input = context.getAssets().open("lake_dawn.png")) {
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
            private Shader light;

            @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
                light = new LinearGradient(0, 0, width * .45f, height,
                        0xfffafcfc, 0xffe6efea, Shader.TileMode.CLAMP);
            }

            @Override protected void onDraw(Canvas canvas) {
                paint.setAlpha(255);
                paint.setShader(light);
                canvas.drawPaint(paint);
                paint.setShader(null);
                Bitmap image = custom ? backdrop : blurred;
                if (image != null) {
                    paint.setAlpha(custom ? 166 : 32);
                    canvas.drawBitmap(image, null, crop(image, getWidth(), getHeight()), paint);
                }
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
        return pane(context, radius, strong, 0);
    }

    LinearLayout pane(Context context, float radius, boolean strong, int landscapeHeight) {
        return new LinearLayout(context) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            private final Path mask = new Path();
            private final int[] here = new int[2];
            private final RectF surface = new RectF();
            private Shader frost;
            private Shader mist;
            private Shader horizon;
            private RectF landscape;

            {
                setWillNotDraw(false);
                setOrientation(VERTICAL);
            }

            @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
                if (landscapeHeight > 0 && backdrop != null && !custom) {
                    landscape = crop(backdrop, width, landscapeHeight);
                    mist = new LinearGradient(0, 0, width, 0, 0xfaffffff, 0x22ffffff, Shader.TileMode.CLAMP);
                    horizon = new LinearGradient(0, landscapeHeight * .55f, 0, landscapeHeight,
                            0x00ffffff, 0xfff9fcfa, Shader.TileMode.CLAMP);
                }
                frost = new LinearGradient(0, 0, width, height, 0xf8ffffff,
                        strong ? 0xe9f6faf8 : 0xd8f4f8f6, Shader.TileMode.CLAMP);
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
                    paint.setAlpha(custom ? 160 : 94);
                    canvas.drawBitmap(blurred, null, behind, paint);
                }
                paint.setAlpha(255);
                paint.setShader(frost);
                canvas.drawRect(surface, paint);
                paint.setShader(null);
                if (landscape != null) {
                    canvas.clipRect(0, 0, getWidth(), landscapeHeight);
                    paint.setAlpha(145);
                    canvas.drawBitmap(backdrop, null, landscape, paint);
                    paint.setAlpha(255);
                    paint.setShader(mist);
                    canvas.drawRect(surface, paint);
                    paint.setShader(horizon);
                    canvas.drawRect(surface, paint);
                    paint.setShader(null);
                }
                canvas.restoreToCount(saved);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.4f);
                paint.setColor(0xffffffff);
                canvas.drawRoundRect(surface, radius, radius, paint);
            }
        };
    }
}
