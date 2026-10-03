package com.farescout.mobile;

import android.annotation.SuppressLint;
import android.app.Activity;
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

import com.google.android.gms.auth.api.signin.GoogleSignIn;
import com.google.android.gms.auth.api.signin.GoogleSignInAccount;
import com.google.android.gms.auth.api.signin.GoogleSignInClient;
import com.google.android.gms.auth.api.signin.GoogleSignInOptions;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.tasks.Task;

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
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Future;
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

public class MainActivity extends Activity {
    private static final String API_BASE = "https://api.stayapi.com";
    private static final String IGNAV_BASE = "https://ignav.com/api";
    private static final String PREFS = "farescout_secure";
    private static final String PREF_API = "stayapi_key_enc";
    private static final String KEY_ALIAS = "farescout_stayapi_key";
    private static final String PREF_IGNAV = "ignav_key_enc";
    private static final String KEY_ALIAS_IGNAV = "farescout_ignav_key";
    private static final String PREF_AUTH_SESSION = "auth_session_enc";
    private static final String PREF_LOCAL_ACCOUNT = "local_account_enc";
    private static final String PREF_FIREBASE_KEY = "firebase_api_key_enc";
    private static final String PREF_GOOGLE_CLIENT = "google_client_id_enc";
    private static final String KEY_ALIAS_AUTH = "farescout_auth_secure";
    private static final int RC_GOOGLE = 4107;
    private final ExecutorService io = Executors.newFixedThreadPool(3);
    private WebView webView;
    private String pendingGoogleRequestId = null;
    private GoogleSignInClient pendingGoogleClient = null;

    @SuppressLint({"SetJavaScriptEnabled", "JavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.rgb(238, 243, 248));
        getWindow().setNavigationBarColor(Color.rgb(238, 243, 248));

        webView = new WebView(this);
        setContentView(webView);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setMediaPlaybackRequiresUserGesture(false);

        webView.addJavascriptInterface(new NativeBridge(this), "FareScoutAndroid");
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                String scheme = u.getScheme();
                if ("file".equalsIgnoreCase(scheme) || "about".equalsIgnoreCase(scheme)) return false;
                openExternal(u.toString());
                return true;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (url != null && (url.startsWith("file:") || url.startsWith("about:"))) return false;
                openExternal(url);
                return true;
            }
        });
        webView.loadUrl("file:///android_asset/index.html");
    }

    private void openExternal(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No browser found for this link.", Toast.LENGTH_SHORT).show();
        }
    }

    @Override public void onBackPressed() {
        if (webView != null && webView.canGoBack()) webView.goBack(); else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        io.shutdownNow();
        if (webView != null) webView.destroy();
        super.onDestroy();
    }

    private class NativeBridge {
        private final Context context;
        NativeBridge(Context context) { this.context = context; }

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

        @JavascriptInterface public void discoverFlights(String requestId, String requestJson) {
            io.execute(() -> {
                JSONObject out;
                try { out = discoverFlightsNative(new JSONObject(requestJson == null ? "{}" : requestJson)); }
                catch (Exception e) { out = errorJson(friendly(e)); }
                callback(requestId, out);
            });
        }

        @JavascriptInterface public String getAuthStatus() {
            try {
                JSONObject session = readSession();
                String firebase = readEncrypted(PREF_FIREBASE_KEY, KEY_ALIAS_AUTH);
                String client = readEncrypted(PREF_GOOGLE_CLIENT, KEY_ALIAS_AUTH);
                JSONObject out = new JSONObject().put("ok", true)
                        .put("loggedIn", session != null && session.optBoolean("loggedIn", false))
                        .put("googleConfigured", firebase != null && firebase.length() > 10 && client != null && client.endsWith("apps.googleusercontent.com"))
                        .put("firebaseConfigured", firebase != null && firebase.length() > 10);
                if (session != null) {
                    out.put("email", session.optString("email", "")).put("provider", session.optString("provider", "Device account"));
                }
                return out.toString();
            } catch (Exception e) { return errorJson("Could not read sign-in state.").toString(); }
        }

        @JavascriptInterface public String saveAuthConfig(String firebaseApiKey, String googleClientId) {
            try {
                String f = firebaseApiKey == null ? "" : firebaseApiKey.trim();
                String g = googleClientId == null ? "" : googleClientId.trim();
                if (!f.isEmpty() && f.length() < 20) return errorJson("Firebase Web API key looks too short.").toString();
                if (!g.isEmpty() && !g.endsWith("apps.googleusercontent.com")) return errorJson("Enter a valid Google Web Client ID.").toString();
                if (!f.isEmpty()) writeEncrypted(PREF_FIREBASE_KEY, KEY_ALIAS_AUTH, f);
                if (!g.isEmpty()) writeEncrypted(PREF_GOOGLE_CLIENT, KEY_ALIAS_AUTH, g);
                return new JSONObject().put("ok", true).put("message", "Login configuration encrypted and saved on this phone.").toString();
            } catch (Exception e) { return errorJson("Could not save login configuration.").toString(); }
        }

        @JavascriptInterface public void emailAuth(String requestId, String requestJson) {
            io.execute(() -> {
                JSONObject out;
                try { out = emailAuthNative(new JSONObject(requestJson == null ? "{}" : requestJson)); }
                catch (Exception e) { out = errorJson(friendlyAuth(e)); }
                callback(requestId, out);
            });
        }

        @JavascriptInterface public void googleSignIn(String requestId, String requestJson) {
            runOnUiThread(() -> startGoogleSignIn(requestId));
        }

        @JavascriptInterface public String signOut() {
            try {
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(PREF_AUTH_SESSION).apply();
                if (pendingGoogleClient != null) pendingGoogleClient.signOut();
                return new JSONObject().put("ok", true).toString();
            } catch (Exception e) { return errorJson("Could not sign out.").toString(); }
        }

        @JavascriptInterface public void openWhatsApp(String phone, String message) {
            runOnUiThread(() -> {
                try {
                    String digits = phone == null ? "919974240386" : phone.replaceAll("[^0-9]", "");
                    String msg = message == null ? "Hi FareScout" : message;
                    openExternal("https://wa.me/" + digits + "?text=" + Uri.encode(msg));
                } catch (Exception e) { Toast.makeText(MainActivity.this, "Could not open WhatsApp.", Toast.LENGTH_SHORT).show(); }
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
                "&rooms=1" +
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
                .put("nights", nights).put("adults", adults).put("currency", currency).put("lookupUsed", lookupUsed)
                .put("scanned", rows).put("totalAvailable", sorted.length()).put("results", sorted)
                .put("best", sorted.length() > 0 ? sorted.getJSONObject(0) : JSONObject.NULL)
                .put("cached", false).put("stale", false).put("retrievedAt", isoNow());
        return out;
    }


    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != RC_GOOGLE) return;
        final String requestId = pendingGoogleRequestId;
        pendingGoogleRequestId = null;
        Task<GoogleSignInAccount> task = GoogleSignIn.getSignedInAccountFromIntent(data);
        try {
            GoogleSignInAccount account = task.getResult(ApiException.class);
            String idToken = account == null ? null : account.getIdToken();
            if (idToken == null || idToken.isEmpty()) throw new Exception("Google did not return an ID token.");
            io.execute(() -> {
                JSONObject out;
                try { out = firebaseGoogleAuth(idToken); }
                catch (Exception e) { out = errorJson(friendlyAuth(e)); }
                callback(requestId, out);
            });
        } catch (Exception e) {
            callback(requestId, errorJson("Google sign-in was cancelled or could not be completed."));
        }
    }

    private void startGoogleSignIn(String requestId) {
        try {
            String clientId = readEncrypted(PREF_GOOGLE_CLIENT, KEY_ALIAS_AUTH);
            String firebaseKey = readEncrypted(PREF_FIREBASE_KEY, KEY_ALIAS_AUTH);
            if (clientId == null || !clientId.endsWith("apps.googleusercontent.com") || firebaseKey == null || firebaseKey.length() < 20) {
                callback(requestId, errorJson("Google sign-in needs Firebase Web API key and Google Web Client ID in Settings."));
                return;
            }
            GoogleSignInOptions gso = new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                    .requestEmail().requestProfile().requestIdToken(clientId).build();
            pendingGoogleClient = GoogleSignIn.getClient(this, gso);
            pendingGoogleRequestId = requestId;
            startActivityForResult(pendingGoogleClient.getSignInIntent(), RC_GOOGLE);
        } catch (Exception e) { callback(requestId, errorJson("Could not start Google sign-in.")); }
    }

    private JSONObject emailAuthNative(JSONObject body) throws Exception {
        String email = body.optString("email", "").trim().toLowerCase(Locale.US);
        String password = body.optString("password", "");
        boolean create = body.optBoolean("create", false);
        if (!email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) throw new Exception("Enter a valid email address.");
        if (password.length() < 6) throw new Exception("Password must be at least 6 characters.");
        String firebaseKey = readEncrypted(PREF_FIREBASE_KEY, KEY_ALIAS_AUTH);
        if (firebaseKey != null && firebaseKey.length() > 20) {
            String endpoint = create ? "accounts:signUp" : "accounts:signInWithPassword";
            JSONObject req = new JSONObject().put("email", email).put("password", password).put("returnSecureToken", true);
            JSONObject raw = postJsonNoAuth("https://identitytoolkit.googleapis.com/v1/" + endpoint + "?key=" + enc(firebaseKey), req, 12000);
            JSONObject session = new JSONObject().put("loggedIn", true).put("email", raw.optString("email", email))
                    .put("provider", "Firebase email").put("localId", raw.optString("localId", ""))
                    .put("idToken", raw.optString("idToken", "")).put("refreshToken", raw.optString("refreshToken", ""));
            saveSession(session);
            return new JSONObject().put("ok", true).put("email", email).put("provider", "Firebase email");
        }
        String packed = readEncrypted(PREF_LOCAL_ACCOUNT, KEY_ALIAS_AUTH);
        JSONObject local = packed == null || packed.isEmpty() ? null : new JSONObject(packed);
        String hash = sha256(email + "|" + password + "|FareScout7");
        if (create) {
            if (local != null && email.equalsIgnoreCase(local.optString("email"))) throw new Exception("This device account already exists. Sign in instead.");
            local = new JSONObject().put("email", email).put("hash", hash);
            writeEncrypted(PREF_LOCAL_ACCOUNT, KEY_ALIAS_AUTH, local.toString());
        } else {
            if (local == null || !email.equalsIgnoreCase(local.optString("email")) || !hash.equals(local.optString("hash"))) throw new Exception("Email or password is incorrect on this device.");
        }
        JSONObject session = new JSONObject().put("loggedIn", true).put("email", email).put("provider", "Secure device email");
        saveSession(session);
        return new JSONObject().put("ok", true).put("email", email).put("provider", "Secure device email");
    }

    private JSONObject firebaseGoogleAuth(String idToken) throws Exception {
        String firebaseKey = readEncrypted(PREF_FIREBASE_KEY, KEY_ALIAS_AUTH);
        if (firebaseKey == null || firebaseKey.length() < 20) throw new Exception("Firebase is not configured.");
        String postBody = "id_token=" + URLEncoder.encode(idToken, "UTF-8") + "&providerId=google.com";
        JSONObject req = new JSONObject().put("postBody", postBody).put("requestUri", "https://farescout.app")
                .put("returnSecureToken", true).put("returnIdpCredential", true);
        JSONObject raw = postJsonNoAuth("https://identitytoolkit.googleapis.com/v1/accounts:signInWithIdp?key=" + enc(firebaseKey), req, 12000);
        String email = raw.optString("email", "Google account");
        JSONObject session = new JSONObject().put("loggedIn", true).put("email", email).put("provider", "Google")
                .put("displayName", raw.optString("displayName", "")).put("photoUrl", raw.optString("photoUrl", ""))
                .put("localId", raw.optString("localId", "")).put("idToken", raw.optString("idToken", ""))
                .put("refreshToken", raw.optString("refreshToken", ""));
        saveSession(session);
        return new JSONObject().put("ok", true).put("email", email).put("provider", "Google");
    }

    private JSONObject readSession() throws Exception {
        String x = readEncrypted(PREF_AUTH_SESSION, KEY_ALIAS_AUTH);
        return x == null || x.isEmpty() ? null : new JSONObject(x);
    }
    private void saveSession(JSONObject session) throws Exception { writeEncrypted(PREF_AUTH_SESSION, KEY_ALIAS_AUTH, session.toString()); }
    private static String sha256(String value) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder b = new StringBuilder(); for (byte x : d) b.append(String.format(Locale.US, "%02x", x)); return b.toString();
    }
    private static String friendlyAuth(Exception e) {
        String m = e.getMessage() == null ? "Authentication failed." : e.getMessage();
        if (m.contains("EMAIL_EXISTS")) return "An account with this email already exists.";
        if (m.contains("INVALID_LOGIN_CREDENTIALS") || m.contains("INVALID_PASSWORD")) return "Email or password is incorrect.";
        if (m.contains("OPERATION_NOT_ALLOWED")) return "Enable this sign-in provider in Firebase Authentication.";
        if (m.contains("TOO_MANY_ATTEMPTS")) return "Too many attempts. Try again later.";
        return m;
    }

    private JSONObject postJsonNoAuth(String urlString, JSONObject body, int timeoutMs) throws Exception {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(urlString).openConnection(); c.setRequestMethod("POST"); c.setConnectTimeout(timeoutMs); c.setReadTimeout(timeoutMs); c.setDoOutput(true);
            c.setRequestProperty("Accept", "application/json"); c.setRequestProperty("Content-Type", "application/json"); c.setRequestProperty("User-Agent", "FareScout-Android/7.0.0");
            byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8); c.getOutputStream().write(bytes);
            int code = c.getResponseCode(); InputStream is = code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream(); String text = readAll(is);
            if (code < 200 || code >= 300) throw new Exception(text == null || text.isEmpty() ? "Authentication HTTP " + code : text);
            return new JSONObject(text);
        } finally { if (c != null) c.disconnect(); }
    }

    private JSONObject searchFlightsNative(JSONObject body) throws Exception {
        JSONArray os = body.optJSONArray("originCodes"), ds = body.optJSONArray("destinationCodes");
        if ((os == null || os.length() <= 1) && (ds == null || ds.length() <= 1)) return searchFlightsNativeSingle(body);
        JSONArray all = new JSONArray(); Set<String> seen = new HashSet<>(); int calls = 0;
        int on = os == null ? 1 : Math.min(os.length(), 6), dn = ds == null ? 1 : Math.min(ds.length(), 6);
        for (int i=0;i<on && calls<12;i++) for (int j=0;j<dn && calls<12;j++) {
            JSONObject q = new JSONObject(body.toString());
            String o = os == null ? body.optString("origin", "AMD") : os.optString(i, "AMD");
            String d = ds == null ? body.optString("destination", "SIN") : ds.optString(j, "SIN");
            q.put("origin", o).put("destination", d); calls++;
            try {
                JSONObject one = searchFlightsNativeSingle(q); JSONArray rows = one.optJSONArray("results");
                if (rows != null) for (int k=0;k<rows.length();k++) { JSONObject r=rows.optJSONObject(k); if(r==null) continue; String key=o+"|"+d+"|"+r.optString("id")+"|"+r.optDouble("price"); if(seen.add(key)) all.put(r); }
            } catch (Exception ignored) {}
        }
        return combineFlightRows(all, body, calls);
    }

    private JSONObject discoverFlightsNative(JSONObject body) throws Exception {
        String key = requireIgnavKey();
        JSONArray os = body.optJSONArray("originCodes"), ds = body.optJSONArray("destinationCodes");
        List<String> origins = jsonStrings(os, body.optString("origin", "AMD"), 20), dests = jsonStrings(ds, body.optString("destination", "SIN"), 8);
        int budget = clamp(body.optInt("searchBudget", 25), 5, 150), adults = clamp(body.optInt("adults", 1), 1, 9);
        int tripLength = clamp(body.optInt("tripLength", 7), 1, 60), windowMonths = clamp(body.optInt("windowMonths", 6), 1, 12);
        String month = body.optString("month", ""), tripType = body.optString("tripType", "oneway"), cabin = body.optString("cabin", "economy");
        boolean directOnly = body.optBoolean("directOnly", false);
        List<String> dates = candidateDates(month, windowMonths, budget);
        List<JSONObject> queries = new ArrayList<>(); int cursor=0;
        while (queries.size() < budget && !dates.isEmpty()) {
            String o=origins.get(cursor % origins.size()), d=dests.get((cursor/origins.size()) % dests.size()), dep=dates.get((cursor/(Math.max(1,origins.size()*dests.size()))) % dates.size());
            JSONObject q=new JSONObject().put("origin",o).put("destination",d).put("departureDate",dep).put("tripType",tripType).put("adults",adults).put("cabin",cabin).put("directOnly",directOnly);
            if ("roundtrip".equals(tripType)) q.put("returnDate", addDaysIso(dep, tripLength)); queries.add(q); cursor++;
            if (cursor > budget*3) break;
        }
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(8, Math.max(3, queries.size()))); List<Callable<JSONArray>> tasks = new ArrayList<>();
        for (JSONObject q : queries) tasks.add(() -> { try { return searchFlightsNativeSingle(q).optJSONArray("results"); } catch (Exception e) { return new JSONArray(); } });
        JSONArray all=new JSONArray(); Set<String> seen=new HashSet<>(); int successful=0;
        try {
            List<Future<JSONArray>> futures = pool.invokeAll(tasks);
            for (int i=0;i<futures.size();i++) { JSONArray rows; try { rows=futures.get(i).get(); } catch(Exception e){continue;} if(rows==null||rows.length()==0)continue; successful++; JSONObject q=queries.get(i);
                for(int k=0;k<rows.length();k++){JSONObject r=rows.optJSONObject(k);if(r==null)continue;r.put("departureDate",q.optString("departureDate"));r.put("returnDate",q.optString("returnDate"));String sig=r.optString("origin")+"|"+r.optString("destination")+"|"+r.optString("departureDate")+"|"+r.optString("airlineCode")+"|"+Math.round(r.optDouble("price"));if(seen.add(sig))all.put(r);}
            }
        } finally { pool.shutdownNow(); }
        JSONObject out=combineFlightRows(all,body,queries.size());out.put("successfulSearches",successful).put("searchBudget",budget).put("mode","discovery");return out;
    }

    private JSONObject combineFlightRows(JSONArray all, JSONObject body, int calls) throws Exception {
        List<JSONObject> list=new ArrayList<>();for(int i=0;i<all.length();i++){JSONObject r=all.optJSONObject(i);if(r!=null)list.add(r);}Collections.sort(list,(a,b)->Double.compare(a.optDouble("price",Double.MAX_VALUE),b.optDouble("price",Double.MAX_VALUE)));
        JSONArray outRows=new JSONArray();for(int i=0;i<Math.min(50,list.size());i++)outRows.put(list.get(i));
        return new JSONObject().put("ok",true).put("results",outRows).put("count",outRows.length()).put("searched",calls).put("tripType",body.optString("tripType","oneway"));
    }
    private static List<String> jsonStrings(JSONArray a,String fallback,int max){List<String> out=new ArrayList<>();if(a!=null)for(int i=0;i<a.length()&&out.size()<max;i++){String v=a.optString(i,"").toUpperCase(Locale.US);if(v.matches("[A-Z]{3}"))out.add(v);}if(out.isEmpty()&&fallback!=null&&fallback.toUpperCase(Locale.US).matches("[A-Z]{3}"))out.add(fallback.toUpperCase(Locale.US));if(out.isEmpty())out.add("AMD");return out;}
    private static List<String> candidateDates(String month,int months,int budget){List<String> out=new ArrayList<>();Calendar c=Calendar.getInstance(TimeZone.getTimeZone("UTC"));c.add(Calendar.DAY_OF_YEAR,7);SimpleDateFormat f=new SimpleDateFormat("yyyy-MM-dd",Locale.US);f.setTimeZone(TimeZone.getTimeZone("UTC"));try{if(month!=null&&month.matches("\\d{4}-\\d{2}")){SimpleDateFormat mf=new SimpleDateFormat("yyyy-MM",Locale.US);mf.setTimeZone(TimeZone.getTimeZone("UTC"));Date d=mf.parse(month);if(d!=null)c.setTime(d);c.set(Calendar.DAY_OF_MONTH,1);int max=c.getActualMaximum(Calendar.DAY_OF_MONTH);for(int day=1;day<=max;day+=Math.max(2,max/Math.max(8,Math.min(14,budget)))){c.set(Calendar.DAY_OF_MONTH,day);out.add(f.format(c.getTime()));}return out;}}catch(Exception ignored){}int days=months*30,step=Math.max(3,days/Math.max(12,Math.min(40,budget)));for(int i=0;i<=days;i+=step){Calendar x=(Calendar)c.clone();x.add(Calendar.DAY_OF_YEAR,i);out.add(f.format(x.getTime()));}return out;}
    private static String addDaysIso(String date,int days){try{SimpleDateFormat f=new SimpleDateFormat("yyyy-MM-dd",Locale.US);f.setTimeZone(TimeZone.getTimeZone("UTC"));Date d=f.parse(date);Calendar c=Calendar.getInstance(TimeZone.getTimeZone("UTC"));c.setTime(d);c.add(Calendar.DAY_OF_YEAR,days);return f.format(c.getTime());}catch(Exception e){return date;}}

    private JSONObject searchFlightsNativeSingle(JSONObject body) throws Exception {
        String key = requireIgnavKey();
        String origin = body.optString("origin", "AMD").trim().toUpperCase(Locale.US);
        String destination = body.optString("destination", "SIN").trim().toUpperCase(Locale.US);
        if (!origin.matches("[A-Z]{3}") || !destination.matches("[A-Z]{3}")) throw new Exception("Use 3-letter airport codes, for example AMD and SIN.");
        String departure = body.optString("departureDate", "").trim();
        String tripType = body.optString("tripType", "roundtrip").trim();
        String returnDate = body.optString("returnDate", "").trim();
        int adults = clamp(body.optInt("adults", 1), 1, 9);
        String cabin = body.optString("cabin", "economy").toLowerCase(Locale.US);
        boolean directOnly = body.optBoolean("directOnly", false);
        if (!departure.matches("\\d{4}-\\d{2}-\\d{2}")) throw new Exception("Select a valid departure date.");
        if ("roundtrip".equals(tripType) && !returnDate.matches("\\d{4}-\\d{2}-\\d{2}")) throw new Exception("Select a valid return date.");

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
            r.put("bookingUrl", googleFlightsUrl(origin,destination,departure,"roundtrip".equals(tripType)?returnDate:""));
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
            c.setRequestProperty("Accept","application/json"); c.setRequestProperty("Content-Type","application/json"); c.setRequestProperty("X-Api-Key",apiKey); c.setRequestProperty("User-Agent","FareScout-Android/6.8.0");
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
            c.setRequestProperty("User-Agent", "FareScout-Android/6.7.0");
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
        runOnUiThread(() -> webView.evaluateJavascript(js, null));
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
    private static String classify(String text) { return text.toLowerCase(Locale.US).matches(".*(dorm|hostel|capsule|pod|backpacker|bunk).*") ? "hostel" : "stay"; }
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
        if (m.contains("HTTP 401") || m.contains("HTTP 403")) return "StayAPI rejected this API key. Check or rotate the key.";
        if (m.contains("timed out") || m.contains("timeout")) return "Live provider took too long. Try Fast · 25 stays again.";
        return m;
    }

    private static JSONArray sortByTotal(JSONArray in) throws Exception {
        java.util.ArrayList<JSONObject> list = new java.util.ArrayList<>();
        for (int i = 0; i < in.length(); i++) list.add(in.getJSONObject(i));
        java.util.Collections.sort(list, (a, b) -> Double.compare(a.optDouble("totalPrice", Double.MAX_VALUE), b.optDouble("totalPrice", Double.MAX_VALUE)));
        JSONArray out = new JSONArray(); for (JSONObject x : list) out.put(x); return out;
    }
}