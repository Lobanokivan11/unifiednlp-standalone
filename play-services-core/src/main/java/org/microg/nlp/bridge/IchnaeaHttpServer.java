package org.microg.nlp.bridge;

import android.location.Location;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import fi.iki.elonen.NanoHTTPD;

public class IchnaeaHttpServer extends NanoHTTPD {

    public interface LocationProviderCallback {
        void requestFreshLocation(LocationResultListener listener);
        Location getLastKnownLocation();
    }

    public interface LocationResultListener {
        void onLocationReceived(Location location);
    }

    private final LocationProviderCallback providerCallback;

    public IchnaeaHttpServer(int port, LocationProviderCallback callback) {
        super("127.0.0.1", 4728);
        this.providerCallback = callback;
    }

    @Override
    protected boolean useGzipWhenAccepted(Response r) {
        return false;
    }

    @Override
    public Response serve(IHTTPSession session) {
        String uri = session.getUri();
        Method method = session.getMethod();
        if (Method.POST.equals(method) && uri != null && uri.startsWith("/v1/geolocate")) {
            try {
                // Вычитываем тело запроса (JSON с вышками и Wi-Fi), чтобы корректно закрыть поток
                Map<String, String> files = new HashMap<>();
                session.parseBody(files);
            } catch (Exception ignored) {
            }

            Location location = fetchLocationFromBackends();
            if (location != null) {
                return buildSuccessResponse(location);
            } else {
                return buildNotFoundResponse();
            }
        }
        if (Method.GET.equals(method) && "/status".equals(uri)) {
            return newFixedLengthResponse(Response.Status.OK, "text/plain", "UnifiedNlp HTTP Bridge is running");
        }

        return newFixedLengthResponse(Response.Status.NOT_FOUND, "application/json", "{\"error\":\"Not Found\"}");
    }

    private Location fetchLocationFromBackends() {
        final Location[] result = new Location[1];
        CountDownLatch latch = new CountDownLatch(1);
        providerCallback.requestFreshLocation(location -> {
            if (location != null) {
                result[0] = location;
                latch.countDown();
            }
        });

        try {
            latch.await(60, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (result[0] == null) {
            result[0] = providerCallback.getLastKnownLocation();
        }

        return result[0];
    }

    private Response buildSuccessResponse(Location loc) {
        try {
            JSONObject locationObj = new JSONObject();
            locationObj.put("lat", loc.getLatitude());
            locationObj.put("lng", loc.getLongitude());

            JSONObject root = new JSONObject();
            root.put("location", locationObj);
            root.put("accuracy", loc.hasAccuracy() ? loc.getAccuracy() : 50.0);

            return newFixedLengthResponse(Response.Status.OK, "application/json", root.toString());
        } catch (JSONException e) {
            return newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "application/json", "{}");
        }
    }

    private Response buildNotFoundResponse() {
        String errorJson = "{\"error\":{\"errors\":[{\"domain\":\"geolocation\",\"reason\":\"notFound\",\"message\":\"Not found\"}],\"code\":404,\"message\":\"Not found\"}}";
        return newFixedLengthResponse(Response.Status.NOT_FOUND, "application/json", errorJson);
    }
}
