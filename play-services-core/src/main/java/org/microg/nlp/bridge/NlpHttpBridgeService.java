package org.microg.nlp.bridge;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.location.Location;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;

import androidx.core.app.NotificationCompat;
import androidx.lifecycle.LifecycleService;

import org.microg.nlp.client.LocationClient;
import org.microg.nlp.service.api.Constants;
import org.microg.nlp.service.api.ILocationListener;
import org.microg.nlp.service.api.LocationRequest;

import java.io.IOException;
import java.util.UUID;

public class NlpHttpBridgeService extends LifecycleService {
    private static final int PORT = 4728;
    private static final String CHANNEL_ID = "nlp_http_bridge";

    private LocationClient client;
    private volatile Location lastLocation = null;
    private IchnaeaHttpServer.LocationResultListener activeListener = null;
    private IchnaeaHttpServer httpServer;

    private final ILocationListener.Stub nlpListener = new ILocationListener.Stub() {
        @Override
        public void onLocation(int statusCode, Location location) {
            if (statusCode == Constants.STATUS_OK && location != null) {
                lastLocation = new Location(location);
                IchnaeaHttpServer.LocationResultListener listener = activeListener;
                if (listener != null) {
                    listener.onLocationReceived(lastLocation);
                }
                activeListener = null;
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        startForegroundNotification();
        initUnifiedNlpBackends();

        httpServer = new IchnaeaHttpServer(PORT, new IchnaeaHttpServer.LocationProviderCallback() {
            @Override
            public void requestFreshLocation(IchnaeaHttpServer.LocationResultListener listener) {
                activeListener = listener;
                String id = UUID.randomUUID().toString();
                Bundle extras = new Bundle();
                extras.putString("packageName", getPackageName());
                client.updateLocationRequest(
                    new LocationRequest(nlpListener, 1000L, 1, id),
                    extras,
                    new kotlin.coroutines.Continuation<kotlin.Unit>() {
                        @androidx.annotation.NonNull
                        @Override
                        public kotlin.coroutines.CoroutineContext getContext() {
                            return kotlin.coroutines.EmptyCoroutineContext.INSTANCE;
                        }

                        @Override
                        public void resumeWith(@androidx.annotation.NonNull Object result) {
                            if (result instanceof kotlin.Result.Failure) {
                                android.util.Log.e("NlpHttpBridge", "error on sending", ((kotlin.Result.Failure) result).exception);
                            }
                        }
                    }
                );
            }

            @Override
            public Location getLastKnownLocation() {
                return lastLocation;
            }
        });

        try {
            httpServer.start();
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private void initUnifiedNlpBackends() {
        client = new LocationClient(this, getLifecycle());
        // Note: client.getLastLocation() is a Kotlin suspend function in the original code.
        // It is bridged here with a background thread; adapt to a blocking or callback API if available.
        new Thread(() -> {
            final Location[] lastHolder = new Location[1];
            final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
            client.getLastLocation(new Bundle(), new kotlin.coroutines.Continuation<Location>() {
                @androidx.annotation.NonNull
                @Override
                public kotlin.coroutines.CoroutineContext getContext() {
                    return kotlin.coroutines.EmptyCoroutineContext.INSTANCE;
                }
                @Override
                public void resumeWith(@androidx.annotation.NonNull Object result) {
                    if (result instanceof Location) {
                        lastHolder[0] = (Location) result;
                    }
                    latch.countDown();
                }
            });
            try {
                latch.await(2, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            Location last = lastHolder[0];
            if (last != null) {
                lastLocation = last;
            }
        }).start();
    }

    private void startForegroundNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "UnifiedNlp HTTP Bridge",
                    NotificationManager.IMPORTANCE_MIN
            );
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }

        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("UnifiedNlp HTTP Bridge is working")
                .setContentText("Port 127.0.0.1:" + PORT)
                .setSmallIcon(android.R.drawable.ic_menu_mapmode)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .build();

        startForeground(101, notification);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        super.onStartCommand(intent, flags, startId);
        return Service.START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (httpServer != null) {
            httpServer.stop();
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        super.onBind(intent);
        return null;
    }
}
