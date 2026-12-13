package cn.qixin.sync;

import android.app.AppOpsManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.location.Criteria;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

public final class MockLocationService extends Service {
    static final String START = "cn.qixin.sync.action.START_MOCK_LOCATION";
    private static final String STOP = "cn.qixin.sync.action.STOP_MOCK_LOCATION";
    private static final String CHANNEL = "qixin-mock-location";
    private static final int NOTIFICATION_ID = 84;
    private static final String AUTHORIZATION = "请在开发者选项的「选择模拟位置信息应用」中选中栖心。";
    private static final String LOCATION_OFF = "请先打开 Android 系统定位。";
    private static final String UNAVAILABLE = "系统模拟定位已停止。请检查设备的定位设置后重试。";

    // The activity, service and handler all use the main thread.
    private static Runnable statusListener;
    private static String status = "模拟定位未开启";
    private static boolean running;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<String> installedProviders = new ArrayList<>();
    private final Runnable refresh = this::publishLocation;
    private LocationManager locations;
    private double latitude;
    private double longitude;

    static String status() { return status; }
    static boolean running() { return running; }

    static void observeStatus(Runnable listener) {
        statusListener = listener;
        listener.run();
    }

    static void removeStatusObserver(Runnable listener) {
        if (statusListener == listener) statusListener = null;
    }

    private static void updateStatus(String message, boolean active) {
        status = message;
        running = active;
        if (statusListener != null) statusListener.run();
    }

    @Override public void onCreate() {
        super.onCreate();
        locations = getSystemService(LocationManager.class);
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, "模拟定位", NotificationManager.IMPORTANCE_LOW));
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || !START.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }

        latitude = intent.getDoubleExtra("latitude", Double.NaN);
        longitude = intent.getDoubleExtra("longitude", Double.NaN);
        String place = intent.getStringExtra("name");
        if (place == null || place.isEmpty()) place = "自定义位置";
        String coordinates = latitude + ", " + longitude;

        Intent stop = new Intent(this, MockLocationService.class).setAction(STOP);
        PendingIntent stopAction = PendingIntent.getService(this, 0, stop, PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle("栖心正在模拟定位")
                .setContentText(place + " · " + coordinates)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_menu_close_clear_cancel, "停止模拟", stopAction).build())
                .build();

        try {
            startForeground(NOTIFICATION_ID, notification);
            if (!authorized(this)) return fail(AUTHORIZATION);
            if (!locationEnabled()) return fail(LOCATION_OFF);
            if (!validCoordinate(latitude, 90) || !validCoordinate(longitude, 180)) {
                return fail("坐标无效，请重新输入。");
            }
            if (installedProviders.isEmpty()) {
                addProvider(LocationManager.GPS_PROVIDER, true, Criteria.ACCURACY_FINE);
                addProvider(LocationManager.NETWORK_PROVIDER, false, Criteria.ACCURACY_COARSE);
                addProvider(LocationManager.FUSED_PROVIDER, false, Criteria.ACCURACY_FINE);
            }
            handler.removeCallbacks(refresh);
            if (publishLocation()) updateStatus("模拟中 · " + place + " · " + coordinates, true);
        } catch (SecurityException error) {
            return fail(authorized(this) ? UNAVAILABLE : AUTHORIZATION);
        } catch (RuntimeException error) {
            Log.w("QixinMockLocation", "Could not start test location providers", error);
            return fail(UNAVAILABLE);
        }
        return START_NOT_STICKY;
    }

    static boolean validCoordinate(double coordinate, double limit) {
        return Double.isFinite(coordinate) && Math.abs(coordinate) <= limit;
    }

    static boolean authorized(Context context) {
        AppOpsManager ops = context.getSystemService(AppOpsManager.class);
        return ops.checkOpNoThrow("android:mock_location", Process.myUid(), context.getPackageName())
                == AppOpsManager.MODE_ALLOWED;
    }

    private boolean locationEnabled() {
        if (Build.VERSION.SDK_INT >= 28) return locations.isLocationEnabled();
        return Settings.Secure.getInt(getContentResolver(), Settings.Secure.LOCATION_MODE, 0) != 0;
    }

    private void addProvider(String provider, boolean satellite, int accuracy) {
        locations.addTestProvider(provider, LocationManager.NETWORK_PROVIDER.equals(provider), satellite, false, false, false, false, false,
                Criteria.POWER_LOW, accuracy);
        installedProviders.add(provider);
        locations.setTestProviderEnabled(provider, true);
    }

    private boolean publishLocation() {
        try {
            if (!authorized(this)) {
                fail(AUTHORIZATION);
                return false;
            }
            if (!locationEnabled()) {
                fail(LOCATION_OFF);
                return false;
            }
            for (String provider : installedProviders) {
                Location fix = new Location(provider);
                fix.setLatitude(latitude);
                fix.setLongitude(longitude);
                fix.setAccuracy(LocationManager.NETWORK_PROVIDER.equals(provider) ? 30f : 5f);
                fix.setTime(System.currentTimeMillis());
                fix.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
                locations.setTestProviderLocation(provider, fix);
            }
            handler.postDelayed(refresh, 2000);
            return true;
        } catch (RuntimeException error) {
            Log.w("QixinMockLocation", "Could not update test location", error);
            fail(authorized(this) ? UNAVAILABLE : AUTHORIZATION);
            return false;
        }
    }

    private int fail(String message) {
        updateStatus(message, false);
        stopSelf();
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(refresh);
        for (String provider : installedProviders) {
            try {
                locations.removeTestProvider(provider);
            } catch (IllegalArgumentException | SecurityException error) {
                Log.w("QixinMockLocation", "Could not remove test provider " + provider, error);
            }
        }
        if (running) updateStatus("模拟定位已停止", false);
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}

