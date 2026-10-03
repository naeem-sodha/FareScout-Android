package com.farescout.mobile;

import android.app.Activity;
import android.os.CancellationSignal;
import android.util.Patterns;
import androidx.credentials.ClearCredentialStateRequest;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.ClearCredentialException;
import androidx.credentials.exceptions.GetCredentialException;
import androidx.credentials.exceptions.NoCredentialException;
import androidx.credentials.exceptions.GetCredentialCancellationException;
import com.google.android.libraries.identity.googleid.GetGoogleIdOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.GoogleAuthProvider;
import org.json.JSONObject;

/** Native authentication: passwords and ID tokens never enter WebView storage. */
final class AuthController {
    interface Reply { void send(String requestId, JSONObject response); }
    private final Activity activity;
    private final Reply reply;
    private FirebaseAuth auth;
    private final CredentialManager credentials;
    private CancellationSignal cancellation;

    AuthController(Activity activity, Reply reply) {
        this.activity = activity;
        this.reply = reply;
        credentials = CredentialManager.create(activity);
        try {
            if (FirebaseApp.getApps(activity).isEmpty()) FirebaseApp.initializeApp(activity);
            if (!FirebaseApp.getApps(activity).isEmpty()) auth = FirebaseAuth.getInstance();
        } catch (Exception ignored) { auth = null; }
    }
    JSONObject status() {
        JSONObject out = new JSONObject();
        try {
            out.put("configured", auth != null);
            FirebaseUser user = auth == null ? null : auth.getCurrentUser();
            if (user == null) out.put("user", JSONObject.NULL);
            else out.put("user", new JSONObject().put("uid", user.getUid())
                    .put("email", user.getEmail()).put("displayName", user.getDisplayName())
                    .put("emailVerified", user.isEmailVerified()));
        } catch (Exception ignored) {}
        return out;
    }
    private void respond(String id, boolean ok, String message) {
        JSONObject out = status();
        try { out.put("ok", ok).put("message", message); } catch (Exception ignored) {}
        reply.send(id, out);
    }
    private boolean ready(String id) {
        if (auth != null) return true;
        respond(id, false, "Firebase is not configured. Add your google-services.json and enable sign-in providers.");
        return false;
    }
    void email(String id, String json) {
        activity.runOnUiThread(() -> {
            if (!ready(id)) return;
            try {
                JSONObject q = new JSONObject(json);
                String email = q.optString("email", "").trim(), password = q.optString("password", ""), mode = q.optString("mode", "signin");
                if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) { respond(id, false, "Enter a valid email address."); return; }
                if ("reset".equals(mode)) {
                    auth.sendPasswordResetEmail(email).addOnCompleteListener(activity, t ->
                            respond(id, t.isSuccessful(), t.isSuccessful() ? "Password reset requested." : message(t.getException())));
                    return;
                }
                if (password.length() < 6) { respond(id, false, "Use a password with at least 6 characters."); return; }
                if ("signup".equals(mode)) {
                    auth.createUserWithEmailAndPassword(email, password).addOnCompleteListener(activity, t -> {
                        if (t.isSuccessful() && auth.getCurrentUser() != null) auth.getCurrentUser().sendEmailVerification();
                        respond(id, t.isSuccessful(), t.isSuccessful() ? "Account created." : message(t.getException()));
                    });
                } else if ("signin".equals(mode)) {
                    auth.signInWithEmailAndPassword(email, password).addOnCompleteListener(activity, t ->
                            respond(id, t.isSuccessful(), t.isSuccessful() ? "Signed in." : message(t.getException())));
                } else respond(id, false, "Unknown authentication action.");
            } catch (Exception e) { respond(id, false, "Could not read the sign-in request."); }
        });
    }
    void google(String id) {
        activity.runOnUiThread(() -> {
            if (!ready(id)) return;
            int res = activity.getResources().getIdentifier("default_web_client_id", "string", activity.getPackageName());
            if (res == 0) { respond(id, false, "Google sign-in needs the Firebase Web OAuth client ID. Enable Google and download the updated google-services.json."); return; }
            String nonce = java.util.UUID.randomUUID().toString();
            GetGoogleIdOption option = new GetGoogleIdOption.Builder().setServerClientId(activity.getString(res))
                    .setFilterByAuthorizedAccounts(false).setAutoSelectEnabled(false).setNonce(nonce).build();
            GetCredentialRequest request = new GetCredentialRequest.Builder().addCredentialOption(option).build();
            cancellation = new CancellationSignal();
            credentials.getCredentialAsync(activity, request, cancellation, activity::runOnUiThread,
                    new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                        @Override public void onResult(GetCredentialResponse response) {
                            try {
                                Credential credential = response.getCredential();
                                if (!(credential instanceof CustomCredential) || !GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(credential.getType())) {
                                    respond(id, false, "Google did not return a supported sign-in credential."); return;
                                }
                                GoogleIdTokenCredential token = GoogleIdTokenCredential.createFrom(credential.getData());
                                auth.signInWithCredential(GoogleAuthProvider.getCredential(token.getIdToken(), null))
                                        .addOnCompleteListener(activity, t -> respond(id, t.isSuccessful(), t.isSuccessful() ? "Signed in with Google." : message(t.getException())));
                            } catch (Exception e) { respond(id, false, "Could not verify the Google sign-in response."); }
                        }
                        @Override public void onError(GetCredentialException e) {
                            if (e instanceof NoCredentialException) respond(id, false, "No Google sign-in credential is available. Add a Google account on this phone or use email sign-in, and check the Firebase signing configuration.");
                            else if (e instanceof GetCredentialCancellationException) respond(id, false, "Google sign-in cancelled. You can try again or use email sign-in.");
                            else respond(id, false, "Google sign-in is unavailable. Check your Google account and Firebase signing fingerprints.");
                        }
                    });
        });
    }
    void logout(String id) {
        activity.runOnUiThread(() -> {
            if (auth != null) auth.signOut();
            credentials.clearCredentialStateAsync(new ClearCredentialStateRequest(), null, activity::runOnUiThread,
                    new CredentialManagerCallback<Void, ClearCredentialException>() {
                        @Override public void onResult(Void value) { respond(id, true, "Signed out."); }
                        @Override public void onError(ClearCredentialException error) { respond(id, true, "Signed out of FareScout."); }
                    });
        });
    }
    void delete(String id) {
        activity.runOnUiThread(() -> {
            if (!ready(id)) return;
            FirebaseUser user = auth.getCurrentUser();
            if (user == null) { respond(id, false, "Sign in before deleting your account."); return; }
            user.delete().addOnCompleteListener(activity, t -> respond(id, t.isSuccessful(), t.isSuccessful() ? "Account deleted." : "Could not delete the account. Sign out and sign in again, then retry."));
        });
    }
    void destroy() { if (cancellation != null) cancellation.cancel(); }
    private static String message(Exception e) {
        if (e == null) return "Authentication could not be completed.";
        if (e instanceof com.google.firebase.FirebaseNetworkException) return "Network unavailable. Check your connection and retry.";
        if (e instanceof com.google.firebase.FirebaseTooManyRequestsException) return "Too many attempts. Please wait before retrying.";
        if (e instanceof com.google.firebase.auth.FirebaseAuthException) {
            String code = ((com.google.firebase.auth.FirebaseAuthException)e).getErrorCode();
            if ("ERROR_EMAIL_ALREADY_IN_USE".equals(code)) return "An account already uses this email. Sign in or reset your password.";
            if ("ERROR_WEAK_PASSWORD".equals(code)) return "Use a stronger password with at least 6 characters.";
            if ("ERROR_OPERATION_NOT_ALLOWED".equals(code)) return "This sign-in provider is disabled in Firebase.";
        }
        return "Sign-in failed. Check your email and password or reset your password.";
    }
}
