package com.alair.maploc;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.widget.TextView;

import org.osmdroid.config.Configuration;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider;
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay;

public class MainActivity extends Activity implements LocationListener {

    private static final String[] PERMS = {
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
    };
    private static final int REQ_PERMS = 1001;

    // Wikimedia OSM "intl" tiles: English labels (OSM standard shows local language)
    private static final org.osmdroid.tileprovider.tilesource.XYTileSource ENGLISH_TILES =
            new org.osmdroid.tileprovider.tilesource.XYTileSource(
                    "WikimediaEN", 0, 19, 256, ".png",
                    new String[]{"https://maps.wikimedia.org/osm-intl/"});

    private LocationManager lm;
    private MapView map;
    private MyLocationNewOverlay locOverlay;
    private TextView status;
    private TextView info;
    private boolean following = true;
    private boolean backgrounded = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // osmdroid setup (cache dir inside app files)
        Configuration.getInstance().load(this,
                getSharedPreferences("osmdroid", MODE_PRIVATE));
        // Wikimedia requires a descriptive UA (403 otherwise)
        Configuration.getInstance().setUserAgentValue(
                "MapLoc/1.0 (android; https://example.org; maploc@example.org)");

        setContentView(buildUi());
        lm = (LocationManager) getSystemService(LOCATION_SERVICE);

        if (hasPerms()) {
            startLocating();
        } else {
            requestPermissions(PERMS, REQ_PERMS);
        }
    }

    private android.view.View buildUi() {
        android.widget.LinearLayout root = new android.widget.LinearLayout(this);
        root.setOrientation(android.widget.LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFFFFFFFF);

        status = new TextView(this);
        status.setTextSize(14);
        status.setPadding(24, 16, 24, 8);
        status.setText("Locating...");
        root.addView(status);

        info = new TextView(this);
        info.setTextSize(12);
        info.setPadding(24, 0, 24, 8);
        root.addView(info);

        map = new MapView(this);
        map.setTileSource(ENGLISH_TILES);
        map.setMultiTouchControls(true);
        map.getController().setZoom(17.0);
        root.addView(map, new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        locOverlay = new MyLocationNewOverlay(
                new GpsMyLocationProvider(this), map);
        locOverlay.enableFollowLocation();
        map.getOverlays().add(locOverlay);

        // tap map to stop following, resume via status tap
        map.setOnClickListener(v -> {
            following = false;
            locOverlay.disableFollowLocation();
            status.setText("Following OFF (tap status to resume)");
        });
        status.setOnClickListener(v -> {
            following = true;
            locOverlay.enableFollowLocation();
            status.setText("Following ON");
        });
        return root;
    }

    private boolean hasPerms() {
        for (String p : PERMS) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED)
                return false;
        }
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (hasPerms()) startLocating();
        else status.setText("Location permission DENIED");
    }

    private void startLocating() {
        // fused provider (framework-level fusion of GPS + network + passives)
        String provider = LocationManager.FUSED_PROVIDER;
        try {
            if (lm.getProvider(provider) == null) {
                provider = LocationManager.GPS_PROVIDER;
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER,
                        1000L, 0f, this);
            }
        } catch (Exception e) {
            provider = LocationManager.GPS_PROVIDER;
        }
        try {
            lm.requestLocationUpdates(provider, 1000L, 0f, this);
            status.setText("Requested: " + provider);
        } catch (Exception e) {
            // fallback: gps + network individually
            try {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this);
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 1000L, 0f, this);
                status.setText("Requested: gps + network");
            } catch (Exception e2) {
                status.setText("Request failed: " + e2.getMessage());
            }
        }
    }

    @Override
    public void onLocationChanged(Location loc) {
        String src = loc.getProvider();
        info.setText(String.format(
                "lat=%.6f  lon=%.6f  acc=%.1fm  source=%s  time=%tT",
                loc.getLatitude(), loc.getLongitude(),
                loc.getAccuracy(), src, loc.getTime()));

        // blue dot moves itself: MyLocationNewOverlay is subscribed via enableMyLocation()
        GeoPoint pt = new GeoPoint(loc.getLatitude(), loc.getLongitude());
        if (following) {
            map.getController().setCenter(pt);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        map.onResume();
        if (hasPerms() && locOverlay != null) locOverlay.enableMyLocation();
        if (backgrounded) {
            backgrounded = false;
            resetAndRelocate();
        }
    }

    @Override protected void onPause() {
        super.onPause();
        map.onPause();
        if (locOverlay != null) locOverlay.disableMyLocation();
    }

    @Override protected void onStop() {
        super.onStop();
        // pressed Home / sent to background: stop locating entirely
        backgrounded = true;
        try { lm.removeUpdates(this); } catch (Exception ignored) {}
    }

    /** Returning from background: drop previous data and locate from scratch. */
    private void resetAndRelocate() {
        status.setText("Locating...");
        info.setText("");
        following = true;

        // fresh overlay -> removes the cached blue dot / last fix
        if (locOverlay != null) {
            locOverlay.disableMyLocation();
            map.getOverlays().remove(locOverlay);
        }
        locOverlay = new MyLocationNewOverlay(
                new GpsMyLocationProvider(this), map);
        locOverlay.enableFollowLocation();
        map.getOverlays().add(locOverlay);
        locOverlay.enableMyLocation();

        // fresh location request
        try { lm.removeUpdates(this); } catch (Exception ignored) {}
        startLocating();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        try { lm.removeUpdates(this); } catch (Exception ignored) {}
    }
}
