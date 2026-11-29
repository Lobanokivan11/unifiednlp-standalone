package org.microg.nlp.bridge

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.location.Location
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.microg.nlp.client.LocationClient
import org.microg.nlp.service.api.Constants
import org.microg.nlp.service.api.ILocationListener
import org.microg.nlp.service.api.LocationRequest
import java.io.IOException
import java.util.UUID

class NlpHttpBridgeService : LifecycleService() {
    private lateinit var client: LocationClient
    @Volatile private var lastLocation: Location? = null
    private var activeListener: IchnaeaHttpServer.LocationResultListener? = null
    private static final int PORT = 4728;
    private static final String CHANNEL_ID = "nlp_http_bridge";
    private IchnaeaHttpServer httpServer;
    private volatile Location lastLocation;

    @Override
    public void onCreate() {
        super.onCreate();
        startForegroundNotification();
        initUnifiedNlpBackends();

        httpServer = new IchnaeaHttpServer(PORT, new IchnaeaHttpServer.LocationProviderCallback() {
            @Override
            override fun requestFreshLocation(listener: IchnaeaHttpServer.LocationResultListener) {
                activeListener = listener
                val id = UUID.randomUUID().toString()
                client.updateLocationRequest(
                    LocationRequest(nlpListener, 1000L, 1, id),
                    Bundle().apply { putString("packageName", packageName) }
                )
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

    private val nlpListener = object : ILocationListener.Stub() {
        override fun onLocation(statusCode: Int, location: Location?) {
            if (statusCode == Constants.STATUS_OK && location != null) {
                lastLocation = Location(location)
                activeListener?.onLocationReceived(lastLocation)
                activeListener = null
            }
        }
    }

    private fun initUnifiedNlpBackends() {
        client = LocationClient(this, lifecycle)
        lifecycleScope.launch {
            client.getLastLocation()?.let { lastLocation = it }
        }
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
                .setSmallIcon(android.R.drawable.ic_map_marker)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .build();

        startForeground(101, notification);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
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
        return null;
    }
}
