package com.farescout.mobile;

import android.annotation.SuppressLint;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Iterator;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public class MainActivity extends ComponentActivity {
    private static final String API_BASE = "https://api.stayapi.com";
    private static final String IGNAV_BASE = "https://ignav.com/api";
    private static final String PREFS = "farescout_secure";
    private static final String PREF_API = "stayapi_key_enc";
    private static final String KEY_ALIAS = "farescout_stayapi_key";
    private static final String PREF_IGNAV = "ignav_key_enc";
    private static final String KEY_ALIAS_IGNAV = "farescout_ignav_key";
    private final ExecutorService io = Executors.newFixedThreadPool(3);
    private WebView webView;
    private AuthController authController;
    private volatile boolean destroyed = false;

    @SuppressLint({"SetJavaScriptEnabled", "JavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        androidx.core.splashscreen.SplashScreen.installSplashScreen(this);
        super.onCreate(savedInstanceState);
        authController = new AuthController(this, this::callback);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { handleBack(); }
        });
        getWindow().setStatusBarColor(Color.rgb(7, 26, 61));
        getWindow().setNavigationBarColor(android.os.Build.VERSION.SDK_INT >= 27 ? Color.WHITE : Color.rgb(7, 26, 61));

        webView = new WebView(this);
        setContentView(webView);
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            webView.setOnApplyWindowInsetsListener((v, insets) -> {
                v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(), insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
                return insets;
            });
        }

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);

        webView.addJavascriptInterface(new NativeBridge(this), "FareScoutAndroid");
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                String scheme = u.getScheme();
                if ("file".equalsIgnoreCase(scheme) && u.toString().startsWith("file:///android_asset/")) return false;
                openExternal(u.toString());
                return true;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (url != null && url.startsWith("file:///android_asset/")) return false;
                openExternal(url);
                return true;
            }
        });
        webView.loadUrl("file:///android_asset/index.html");
    }

    private void openExternal(String url) {
        if (url == null) return;
        String scheme = Uri.parse(url).getScheme();
        if (!("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme) || "mailto".equalsIgnoreCase(scheme))) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No browser found for this link.", Toast.LENGTH_SHORT).show();
        }
    }

    private void handleBack() {
        if (webView == null) { finish(); return; }
        webView.evaluateJavascript("window.FareScoutUI ? window.FareScoutUI.back() : false", value -> {
            if (!"true".equals(value)) finish();
        });
    }

    @Override protected void onDestroy() {
        destroyed = true;
        if (authController != null) authController.destroy();
        io.shutdownNow();
        if (webView != null) webView.destroy();
        super.onDestroy();
    }

    private class NativeBridge {
        private final Context context;
        NativeBridge(Context context) { this.context = context; }

        @JavascriptInterface public String getAuthStatus() { return authController.status().toString(); }
        @JavascriptInterface public void authenticate(String id, String json) { authController.email(id, json); }
        @JavascriptInterface public void googleSignIn(String id) { authController.google(id); }
        @JavascriptInterface public void logout(String id) { authController.logout(id); }
        @JavascriptInterface public void deleteAccount(String id) { authController.delete(id); }

        @JavascriptInterface public String getStatus() {
            try {
                String key = readApiKey();
                return new JSONObject().put("ok", true).put("configured", key != null && !key.isEmpty()).put("live", JSONObject.NULL)
                        .put("message", (key != null && !key.isEmpty()) ? "StayAPI key is stored securely on this phone." : "StayAPI key is not configured.").toString();
            } catch (Exception e) {
                return errorJson("Could not read encrypted API key.").toString();
            }
        }

        @JavascriptInterface public String saveApiKey(String key) {
            try {
                String clean = key == null ? "" : key.trim();
                if (clean.length() < 8) return errorJson("Enter a valid StayAPI key.").toString();
                if (clean.length() > 500) return errorJson("API key is too long.").toString();
                writeApiKey(clean);
                return new JSONObject().put("ok", true).put("configured", true).put("message", "API key encrypted and saved on this phone.").toString();
            } catch (Exception e) {
                return errorJson("Could not securely save API key.").toString();
            }
        }

        @JavascriptInterface public void testConnection(String requestId) {
            io.execute(() -> {
                JSONObject out;
                try {
                    String key = requireKey();
                    JSONObject usage = getJson(API_BASE + "/v1/account/usage", key, 7000);
                    out = new JSONObject().put("ok", true).put("configured", true).put("live", true).put("message", "StayAPI connection successful.");
                    copyIfPresent(usage, out, "tier", "used", "limit", "quota", "remaining");
                } catch (Exception e) {
                    out = new JSONObject();
                    try { out.put("ok", false).put("configured", hasKey()).put("live", false).put("message", friendly(e)); } catch (Exception ignored) {}
                }
                callback(requestId, out);
            });
        }

        @JavascriptInterface public void searchStays(String requestId, String requestJson) {
            io.execute(() -> {
                JSONObject out;
                try {
                    JSONObject body = new JSONObject(requestJson == null ? "{}" : requestJson);
                    out = search(body);
                } catch (Exception e) {
                    out = errorJson(friendly(e));
                }
                callback(requestId, out);
            });
        }

        @JavascriptInterface public String getFlightStatus() {
            try {
                String key = readEncrypted(PREF_IGNAV, KEY_ALIAS_IGNAV);
                return new JSONObject().put("ok", true).put("configured", key != null && !key.isEmpty())
                        .put("message", (key != null && !key.isEmpty()) ? "Ignav key is stored securely on this phone." : "Ignav key is not configured.").toString();
            } catch (Exception e) { return errorJson("Could not read encrypted Ignav key.").toString(); }
        }

        @JavascriptInterface public String saveIgnavKey(String key) {
            try {
                String clean = key == null ? "" : key.trim();
                if (clean.length() < 8) return errorJson("Enter a valid Ignav API key.").toString();
                if (clean.length() > 500) return errorJson("API key is too long.").toString();
                writeEncrypted(PREF_IGNAV, KEY_ALIAS_IGNAV, clean);
                return new JSONObject().put("ok", true).put("configured", true).put("message", "Ignav API key encrypted and saved on this phone.").toString();
            } catch (Exception e) { return errorJson("Could not securely save Ignav key.").toString(); }
        }

        @JavascriptInterface public void testIgnavConnection(String requestId) {
            io.execute(() -> {
                JSONObject out;
                try {
                    String key = requireIgnavKey();
                    JSONObject body = new JSONObject().put("origin", "AMD").put("destination", "DEL")
                            .put("departure_date", futureDate(14)).put("adults", 1).put("cabin_class", "economy").put("market", "IN");
                    JSONObject raw = postJson(IGNAV_BASE + "/fares/one-way", body, key, 10000);
                    out = new JSONObject().put("ok", true).put("configured", true).put("live", true)
                            .put("itineraries", raw.optJSONArray("itineraries") == null ? 0 : raw.optJSONArray("itineraries").length())
                            .put("message", "Ignav connection successful.");
                } catch (Exception e) {
                    out = errorJson(friendly(e));
                    try { out.put("configured", hasIgnavKey()).put("live", false); } catch (Exception ignored) {}
                }
                callback(requestId, out);
            });
        }

        @JavascriptInterface public void searchFlights(String requestId, String requestJson) {
            io.execute(() -> {
                JSONObject out;
                try { out = searchFlightsNative(new JSONObject(requestJson == null ? "{}" : requestJson)); }
                catch (Exception e) { out = errorJson(friendly(e)); }
                callback(requestId, out);
            });
        }

        @JavascriptInterface public void openUrl(String url) { runOnUiThread(() -> openExternal(url)); }

        @JavascriptInterface public String deviceInfo() {
            try {
                return new JSONObject().put("android", true).put("sdk", android.os.Build.VERSION.SDK_INT)
                        .put("device", Settings.Secure.getString(getContentResolver(), Settings.Secure.ANDROID_ID) != null).toString();
            } catch (Exception e) { return "{\"android\":true}"; }
        }
    }

    private JSONObject search(JSONObject body) throws Exception {
        String key = requireKey();
        String destination = body.optString("destination", "Singapore").trim();
        if (destination.isEmpty()) destination = "Singapore";
        String checkin = body.optString("checkin", "");
        String checkout = body.optString("checkout", "");
        int nights = nights(checkin, checkout);
        if (nights < 1) throw new Exception("Check-out must be after check-in.");
        if (nights > 60) throw new Exception("Stay length must be 60 nights or less.");
        int adults = clamp(body.optInt("adults", 2), 1, 8);
        int rows = clamp(body.optInt("rows", 25), 10, 100);
        int rooms = clamp(body.optInt("rooms", 1), 1, 8);
        if (checkin.compareTo(new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date())) < 0) throw new Exception("Check-in cannot be in the past.");
        String currency = body.optString("currency", "INR").toUpperCase(Locale.US).replaceAll("[^A-Z]", "");
        if (currency.length() != 3) currency = "INR";

        String destId = "-73635";
        String destType = "CITY";
        String normalized = "Singapore, Singapore";
        boolean lookupUsed = false;
        if (!destination.toLowerCase(Locale.US).startsWith("singapore")) {
            String lu = API_BASE + "/v1/booking/destinations/lookup?query=" + enc(destination) + "&language=en-us";
            JSONObject lookup = getJson(lu, key, 7000);
            destId = lookup.optString("dest_id", "");
            if (destId.isEmpty()) throw new Exception("Could not resolve this destination.");
            destType = lookup.optString("dest_type", "CITY");
            normalized = lookup.optString("normalized_query", destination);
            lookupUsed = true;
        }

        String url = API_BASE + "/v1/booking/search" +
                "?dest_id=" + enc(destId) +
                "&dest_type=" + enc(destType) +
                "&checkin=" + enc(checkin) +
                "&checkout=" + enc(checkout) +
                "&adults=" + adults +
                "&rooms=" + rooms +
                "&rows_per_page=" + rows +
                "&offset=0&language=en-us&currency=" + enc(currency);

        JSONObject raw = getJson(url, key, 12000);
        JSONArray source = raw.optJSONArray("data");
        if (source == null) {
            JSONObject data = raw.optJSONObject("data");
            if (data != null) source = data.optJSONArray("hotels");
        }
        if (source == null) source = new JSONArray();

        JSONArray results = new JSONArray();
        for (int i = 0; i < source.length(); i++) {
            JSONObject h = source.optJSONObject(i);
            if (h == null) continue;
            double total = number(h, "min_total_price");
            JSONObject price = h.optJSONObject("price");
            if (!(total > 0) && price != null) {
                total = price.optDouble("amount", Double.NaN);
                if (!(total > 0)) total = price.optDouble("value", Double.NaN);
            }
            if (!(total > 0)) continue;
            String name = first(h.optString("hotel_name", ""), h.optString("name", ""), "Stay");
            String unit = first(h.optString("unit_configuration_label", ""), h.optString("room_name", ""), "");
            String cur = first(h.optString("currency_code", ""), price == null ? "" : price.optString("currency", ""), currency).toUpperCase(Locale.US);
            JSONObject x = new JSONObject();
            x.put("hotelId", first(h.optString("hotel_id", ""), h.optString("id", ""), ""));
            x.put("name", name);
            x.put("url", first(h.optString("url", ""), h.optString("booking_url", ""), ""));
            x.put("imageUrl", first(h.optString("image_url", ""), h.optString("main_photo", ""), ""));
            putNullableNumber(x, "starRating", h, "star_rating");
            double review = h.has("review_score") ? h.optDouble("review_score", Double.NaN) : nestedNumber(h, "rating", "score");
            x.put("reviewScore", Double.isNaN(review) ? JSONObject.NULL : review);
            double reviewCount = h.has("review_count") ? h.optDouble("review_count", Double.NaN) : nestedNumber(h, "rating", "review_count");
            x.put("reviewCount", Double.isNaN(reviewCount) ? JSONObject.NULL : reviewCount);
            x.put("reviewWord", first(h.optString("review_score_word", ""), nestedString(h, "rating", "display"), ""));
            x.put("address", h.optString("address", ""));
            double distance = h.optDouble("distance_from_center", Double.NaN);
            x.put("distanceKm", Double.isNaN(distance) ? JSONObject.NULL : distance);
            x.put("unitLabel", unit);
            x.put("totalPrice", total);
            x.put("nightlyPrice", total / nights);
            x.put("currency", cur);
            x.put("freeCancellation", truthy(h, "is_free_cancellable") || h.optBoolean("free_cancellation", false));
            x.put("noPrepayment", truthy(h, "is_no_prepayment_block") || h.optBoolean("no_prepayment", false));
            x.put("checkin", first(h.optString("checkin", ""), checkin));
            x.put("checkout", first(h.optString("checkout", ""), checkout));
            x.put("nights", nights);
            x.put("category", classify(name + " " + unit));
            results.put(x);
        }

        JSONArray sorted = sortByTotal(results);
        JSONObject out = new JSONObject();
        out.put("ok", true).put("source", "StayAPI / Booking.com").put("destination", normalized)
                .put("destId", destId).put("destType", destType).put("checkin", checkin).put("checkout", checkout)
                .put("nights", nights).put("adults", adults).put("rooms", rooms).put("currency", currency).put("lookupUsed", lookupUsed)
                .put("scanned", rows).put("totalAvailable", sorted.length()).put("results", sorted)
                .put("best", sorted.length() > 0 ? sorted.getJSONObject(0) : JSONObject.NULL)
                .put("cached", false).put("stale", false).put("retrievedAt", isoNow());
        return out;
    }

    private JSONObject searchFlightsNative(JSONObject body) throws Exception {
        String key = requireIgnavKey();
        String origin = body.optString("origin", "AMD").trim().toUpperCase(Locale.US);
        String destination = body.optString("destination", "SIN").trim().toUpperCase(Locale.US);
        if (!origin.matches("[A-Z]{3}") || !destination.matches("[A-Z]{3}")) throw new Exception("Use 3-letter airport codes, for example AMD and SIN.");
        String departure = body.optString("departureDate", "").trim();
        String tripType = body.optString("tripType", "roundtrip").trim();
        if (!("roundtrip".equals(tripType) || "oneway".equals(tripType))) throw new Exception("Choose one way or round trip.");
        if (origin.equals(destination)) throw new Exception("Departure and destination must be different.");
        String returnDate = body.optString("returnDate", "").trim();
        int adults = clamp(body.optInt("adults", 1), 1, 9);
        String cabin = body.optString("cabin", "economy").toLowerCase(Locale.US);
        boolean directOnly = body.optBoolean("directOnly", false);
        if (!departure.matches("\\d{4}-\\d{2}-\\d{2}")) throw new Exception("Select a valid departure date.");
        if ("roundtrip".equals(tripType) && !returnDate.matches("\\d{4}-\\d{2}-\\d{2}")) throw new Exception("Select a valid return date.");

        SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd", Locale.US); df.setLenient(false);
        Date departDate = df.parse(departure);
        if (departDate == null || !df.format(departDate).equals(departure) || departure.compareTo(df.format(new Date())) < 0) throw new Exception("Choose a valid future departure date.");
        if ("roundtrip".equals(tripType) && nights(departure, returnDate) < 1) throw new Exception("Return must be after departure.");
        if (!("economy".equals(cabin) || "premium_economy".equals(cabin) || "business".equals(cabin) || "first".equals(cabin))) throw new Exception("Choose a supported cabin class.");

        JSONObject req = new JSONObject().put("origin", origin).put("destination", destination)
                .put("departure_date", departure).put("adults", adults).put("cabin_class", cabin).put("market", "IN")
                .put("allow_self_transfer", true);
        if ("roundtrip".equals(tripType)) req.put("return_date", returnDate);
        if (directOnly) req.put("max_stops", 0);
        String endpoint = "roundtrip".equals(tripType) ? "/fares/round-trip" : "/fares/one-way";
        JSONObject raw = postJson(IGNAV_BASE + endpoint, req, key, 12000);
        JSONArray its = raw.optJSONArray("itineraries"); if (its == null) its = new JSONArray();
        JSONArray results = new JSONArray();
        for (int i=0;i<its.length();i++) {
            JSONObject it=its.optJSONObject(i); if(it==null) continue;
            JSONObject price=it.optJSONObject("price"); double amount=price==null?Double.NaN:price.optDouble("amount",Double.NaN);
            if(!Double.isFinite(amount)||amount<=0) continue;
            JSONObject out=it.optJSONObject("outbound");
            JSONArray segs=out==null?null:out.optJSONArray("segments"); if(segs==null||segs.length()==0) continue;
            JSONObject firstSeg=segs.optJSONObject(0), lastSeg=segs.optJSONObject(segs.length()-1); if(firstSeg==null||lastSeg==null) continue;
            JSONObject inboundRequired=it.optJSONObject("inbound");
            JSONArray requiredSegments=inboundRequired==null?null:inboundRequired.optJSONArray("segments");
            if ("roundtrip".equals(tripType) && (requiredSegments==null || requiredSegments.length()==0)) continue;
            JSONObject r=new JSONObject();
            r.put("id", it.optString("ignav_id", ""));
            r.put("price", amount); r.put("currency", price.optString("currency", "INR"));
            r.put("verified", "verified".equalsIgnoreCase(price.optString("status", "")));
            r.put("airline", first(firstSeg.optString("marketing_carrier_name", ""), firstSeg.optString("operating_carrier_name", ""), firstSeg.optString("marketing_carrier_code", ""), "Airline"));
            r.put("airlineCode", first(firstSeg.optString("marketing_carrier_code", ""), firstSeg.optString("operating_carrier_code", "")));
            r.put("flightNumber", firstSeg.optString("flight_number", ""));
            r.put("depart", firstSeg.optString("departure_time_local", "").replace("T", " "));
            r.put("arrive", lastSeg.optString("arrival_time_local", "").replace("T", " "));
            r.put("origin", first(firstSeg.optString("departure_airport", ""), origin));
            r.put("destination", first(lastSeg.optString("arrival_airport", ""), destination));
            r.put("stops", Math.max(0,segs.length()-1));
            r.put("durationMinutes", out.optInt("duration_minutes",0));
            JSONObject inbound=it.optJSONObject("inbound"); JSONArray ins=inbound==null?null:inbound.optJSONArray("segments");
            if(ins!=null&&ins.length()>0){ JSONObject a=ins.optJSONObject(0),z=ins.optJSONObject(ins.length()-1); if(a!=null&&z!=null){r.put("returnDepart",a.optString("departure_time_local","").replace("T"," "));r.put("returnArrive",z.optString("arrival_time_local","").replace("T"," "));r.put("returnStops",Math.max(0,ins.length()-1));r.put("returnDurationMinutes",inbound.optInt("duration_minutes",0));}}
            String providerUrl = first(it.optString("booking_url", ""), it.optString("deep_link", ""));
            if (!providerUrl.startsWith("https://")) providerUrl = googleFlightsUrl(origin,destination,departure,"roundtrip".equals(tripType)?returnDate:"") + "&adults=" + adults + "&cabin=" + enc(cabin);
            r.put("bookingUrl", providerUrl);
            if (it.has("checked_baggage_included")) r.put("checkedBaggage", it.optBoolean("checked_baggage_included", false));
            results.put(r);
        }
        java.util.List<JSONObject> sorted=new java.util.ArrayList<>(); for(int i=0;i<results.length();i++) sorted.add(results.getJSONObject(i));
        java.util.Collections.sort(sorted,(a,b)->Double.compare(a.optDouble("price",Double.MAX_VALUE),b.optDouble("price",Double.MAX_VALUE)));
        JSONArray finalRows=new JSONArray(); for(int i=0;i<Math.min(30,sorted.size());i++) finalRows.put(sorted.get(i));
        return new JSONObject().put("ok",true).put("results",finalRows).put("origin",origin).put("destination",destination).put("departureDate",departure).put("returnDate",returnDate).put("tripType",tripType).put("count",finalRows.length());
    }

    private JSONObject postJson(String urlString, JSONObject body, String apiKey, int timeoutMs) throws Exception {
        HttpURLConnection c=null;
        try{
            c=(HttpURLConnection)new URL(urlString).openConnection(); c.setRequestMethod("POST"); c.setConnectTimeout(timeoutMs); c.setReadTimeout(timeoutMs); c.setDoOutput(true);
            c.setRequestProperty("Accept","application/json"); c.setRequestProperty("Content-Type","application/json"); c.setRequestProperty("X-Api-Key",apiKey); c.setRequestProperty("User-Agent","FareScout-Android/7.0.0");
            byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8); c.getOutputStream().write(bytes);
            int code=c.getResponseCode(); InputStream is=code>=200&&code<300?c.getInputStream():c.getErrorStream(); String text=readAll(is);
            if(code<200||code>=300){String msg=text;try{JSONObject e=new JSONObject(text);msg=first(nestedString(e,"error","message"),e.optString("message",""),e.optString("error",""),"Provider returned HTTP "+code);}catch(Exception ignored){} throw new Exception("HTTP "+code+": "+msg);}
            return new JSONObject(text);
        }finally{if(c!=null)c.disconnect();}
    }

    private String requireIgnavKey() throws Exception { String key=readEncrypted(PREF_IGNAV,KEY_ALIAS_IGNAV); if(key==null||key.trim().isEmpty()) throw new Exception("Connect an Ignav API key first."); return key.trim(); }
    private boolean hasIgnavKey(){try{String k=readEncrypted(PREF_IGNAV,KEY_ALIAS_IGNAV);return k!=null&&!k.trim().isEmpty();}catch(Exception e){return false;}}
    private static String futureDate(int days){java.util.Calendar c=java.util.Calendar.getInstance(TimeZone.getTimeZone("UTC"));c.add(java.util.Calendar.DAY_OF_YEAR,days);return new SimpleDateFormat("yyyy-MM-dd",Locale.US){{setTimeZone(TimeZone.getTimeZone("UTC"));}}.format(c.getTime());}
    private static String googleFlightsUrl(String o,String d,String dep,String ret){try{String q="Flights from "+o+" to "+d+" on "+dep+(ret==null||ret.isEmpty()?"":" returning "+ret);return "https://www.google.com/travel/flights?q="+URLEncoder.encode(q,"UTF-8");}catch(Exception e){return "https://www.google.com/travel/flights";}}

    private JSONObject getJson(String urlString, String apiKey, int timeoutMs) throws Exception {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(urlString).openConnection();
            c.setRequestMethod("GET");
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("x-api-key", apiKey);
            c.setRequestProperty("User-Agent", "FareScout-Android/7.0.0");
            int code = c.getResponseCode();
            InputStream is = code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream();
            String text = readAll(is);
            if (code < 200 || code >= 300) {
                String msg = text;
                try {
                    JSONObject e = new JSONObject(text);
                    msg = first(e.optString("detail", ""), e.optString("message", ""), e.optString("error", ""), "Provider returned HTTP " + code);
                } catch (Exception ignored) {}
                throw new Exception("HTTP " + code + ": " + msg);
            }
            return new JSONObject(text);
        } finally { if (c != null) c.disconnect(); }
    }

    private static String readAll(InputStream is) throws Exception {
        if (is == null) return "{}";
        BufferedReader r = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
        StringBuilder b = new StringBuilder(); String line;
        while ((line = r.readLine()) != null) b.append(line);
        return b.toString();
    }

    private void callback(String requestId, JSONObject out) {
        final String js = "window.FareScoutNative&&window.FareScoutNative.resolve(" + JSONObject.quote(requestId == null ? "" : requestId) + "," + out.toString() + ");";
        runOnUiThread(() -> { if (!destroyed && webView != null) webView.evaluateJavascript(js, null); });
    }

    private JSONObject errorJson(String message) {
        JSONObject o = new JSONObject();
        try { o.put("ok", false).put("error", message).put("message", message); } catch (Exception ignored) {}
        return o;
    }

    private String requireKey() throws Exception {
        String key = readApiKey();
        if (key == null || key.trim().isEmpty()) throw new Exception("Connect a StayAPI key first.");
        return key.trim();
    }
    private boolean hasKey() { try { String k = readApiKey(); return k != null && !k.trim().isEmpty(); } catch (Exception e) { return false; } }

    private void writeApiKey(String value) throws Exception { writeEncrypted(PREF_API, KEY_ALIAS, value); }
    private String readApiKey() throws Exception { return readEncrypted(PREF_API, KEY_ALIAS); }
    private SecretKey getOrCreateSecretKey() throws Exception { return getOrCreateSecretKey(KEY_ALIAS); }
    private void writeEncrypted(String pref, String alias, String value) throws Exception {
        SecretKey key=getOrCreateSecretKey(alias); Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE,key);
        byte[] iv=cipher.getIV(), enc=cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
        String packed=Base64.encodeToString(iv,Base64.NO_WRAP)+"."+Base64.encodeToString(enc,Base64.NO_WRAP);
        getSharedPreferences(PREFS,MODE_PRIVATE).edit().putString(pref,packed).apply();
    }
    private String readEncrypted(String pref, String alias) throws Exception {
        String packed=getSharedPreferences(PREFS,MODE_PRIVATE).getString(pref,""); if(packed==null||packed.isEmpty())return "";
        String[] parts=packed.split("\\.",2); if(parts.length!=2)return ""; byte[] iv=Base64.decode(parts[0],Base64.NO_WRAP),enc=Base64.decode(parts[1],Base64.NO_WRAP);
        SecretKey key=getOrCreateSecretKey(alias); Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,iv));
        return new String(cipher.doFinal(enc),StandardCharsets.UTF_8);
    }
    private SecretKey getOrCreateSecretKey(String alias) throws Exception {
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null); if(ks.containsAlias(alias))return ((KeyStore.SecretKeyEntry)ks.getEntry(alias,null)).getSecretKey();
        KeyGenerator kg=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return kg.generateKey();
    }

    private static String enc(String x) throws Exception { return URLEncoder.encode(x == null ? "" : x, "UTF-8"); }
    private static int clamp(int x, int lo, int hi) { return Math.max(lo, Math.min(hi, x)); }
    private static String first(String... xs) { for (String x : xs) if (x != null && !x.trim().isEmpty()) return x.trim(); return ""; }
    private static String classify(String text) { String t = text.toLowerCase(Locale.US); if(t.matches(".*(capsule|pod).*")) return "capsule"; if(t.matches(".*(dorm|hostel|backpacker|bunk).*")) return "hostel"; if(t.contains("hotel")) return "hotel"; return "stay"; }
    private static boolean truthy(JSONObject o, String k) { return o.optBoolean(k, false) || o.optInt(k, 0) != 0 || "true".equalsIgnoreCase(o.optString(k, "")); }
    private static double number(JSONObject o, String k) { return o.has(k) ? o.optDouble(k, Double.NaN) : Double.NaN; }
    private static double nestedNumber(JSONObject o, String obj, String k) { JSONObject x = o.optJSONObject(obj); return x == null ? Double.NaN : x.optDouble(k, Double.NaN); }
    private static String nestedString(JSONObject o, String obj, String k) { JSONObject x = o.optJSONObject(obj); return x == null ? "" : x.optString(k, ""); }
    private static void putNullableNumber(JSONObject out, String outKey, JSONObject in, String inKey) throws Exception { double v = in.optDouble(inKey, Double.NaN); out.put(outKey, Double.isNaN(v) ? JSONObject.NULL : v); }
    private static void copyIfPresent(JSONObject src, JSONObject dst, String... keys) throws Exception { for (String k : keys) if (src.has(k)) dst.put(k, src.get(k)); }

    private static int nights(String checkin, String checkout) throws Exception {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US); f.setLenient(false); f.setTimeZone(TimeZone.getTimeZone("UTC"));
        Date a = f.parse(checkin), b = f.parse(checkout); if (a == null || b == null) return 0;
        return (int) Math.round((b.getTime() - a.getTime()) / 86400000.0);
    }
    private static String isoNow() { SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US); f.setTimeZone(TimeZone.getTimeZone("UTC")); return f.format(new Date()); }
    private static String friendly(Exception e) {
        String m = e.getMessage() == null ? "Request failed." : e.getMessage();
        if (m.contains("HTTP 401") || m.contains("HTTP 403")) return "The provider rejected this API key. Check or rotate the key.";
        if (m.contains("timed out") || m.contains("timeout")) return "The live provider took too long. Retry the request or use a direct comparison link.";
        return m;
    }

    private static JSONArray sortByTotal(JSONArray in) throws Exception {
        java.util.ArrayList<JSONObject> list = new java.util.ArrayList<>();
        for (int i = 0; i < in.length(); i++) list.add(in.getJSONObject(i));
        java.util.Collections.sort(list, (a, b) -> Double.compare(a.optDouble("totalPrice", Double.MAX_VALUE), b.optDouble("totalPrice", Double.MAX_VALUE)));
        JSONArray out = new JSONArray(); for (JSONObject x : list) out.put(x); return out;
    }
}
