# FareScout Android — 7.0.0

Reference-style mobile travel app with a bundled UI and native Android provider/authentication bridge. The existing package remains `com.farescout.mobile`. The native bridges retain Ignav flight search, StayAPI accommodation search and AES-GCM key encryption using Android Keystore.

## What changed

- Navy/white/cyan UI, compact fields, proper hotel icons, responsive bottom navigation and accessible tap targets.
- Singapore welcome artwork, three onboarding slides, restrained transitions and reduced-motion support.
- Home, Flights, Stays, Saved and Profile/More screens with working navigation, local recent searches and saved quotes.
- Local discovery catalog with 6,073 IATA airports in 235 countries/territories; city/name/code/country/alias matching and generic airport groups. Mumbai includes BOM/NMI; Goa includes GOI/GOX.
- Exact one-way and round-trip searches. Round-trip cards require inbound segments. Flexible discovery samples dates/airports with a user-selected maximum of 24 native requests.
- Price/duration/stops sorting, flight airline/time/direct/baggage filters and stay type/rating/cancellation/price filters. Baggage filter excludes rows without explicit inclusion data.
- Bundled illustrative neighborhood artwork; actual hotel photos, quotes and ratings are shown only when provided. Missing property photos are labeled honestly.
- Native Firebase email signup/sign-in/reset/session/sign-out/deletion and Google Credential Manager integration. Without project configuration, sign-in reports that limitation and guest exploration remains available.
- Adaptive/monochrome launcher assets and a splash screen. Debug APK pipeline, optional signed AAB, release shrinker and lint validation.

## Source layout and builds

`overrides/` is the editable source of the shipping app. Historical encoded bases remain unchanged. Run:

```bash
python3 tools/prepare-android.py
cd android
gradle :app:assembleDebug :app:bundleRelease :app:lintDebug --no-daemon
```

Use Java 17, Gradle 8.13, Android SDK platform 36 and Build Tools 35.0.0. Do not edit the generated `android/` tree and expect those changes to persist through reconstruction; edit `overrides/` instead.

GitHub Actions runs on main, `codex/**` branches and PRs. It exports a debug APK, public signing fingerprints, lint report and UI screenshots. Its UI fixtures live in `tests/`, never in Android assets. A successful build is not evidence of successful real account or provider operations.

## Firebase / Google configuration

1. In your own Firebase project, register Android package `com.farescout.mobile`.
2. Enable Email/Password and Google in Authentication. Set the support email to `pasandonlineservices@gmail.com` if this is the verified account you want to use.
3. Add SHA-1 and SHA-256 fingerprints for the certificate signing the installed build. Debug GitHub builds use a generated debug key unless you supply a stable development signing setup; the pipeline exports that build's fingerprints.
4. For Google Play builds, also register the **Play App Signing** certificate, not only the upload certificate.
5. Download the updated `google-services.json`; it must include the Web OAuth client (`default_web_client_id`) for Credential Manager.
6. Locally, put it in generated `android/app/google-services.json` after reconstruction. In GitHub, set repository secret `FIREBASE_CONFIG_JSON` to its JSON contents. It is not committed.
7. Rebuild, install that exact APK, and verify signup, email login, reset, Google login, persistent session, logout and deletion. Sending a verification email is implemented; delivery still depends on Firebase configuration.

The app does not invent a Firebase project or accept UI-only login success. There is no service account, client secret or provider API key in the source.

## Provider settings

On the phone, open More. Paste your Ignav and StayAPI keys into their password fields, save, then test. Tests can consume provider credits. Keys are encrypted with Android Keystore and the existing preference names are retained for upgrade compatibility. A configured key is not labeled live until a provider call succeeds.

Ignav endpoint contract is inherited from the repository: `https://ignav.com/api/fares/one-way` and `/fares/round-trip`. StayAPI uses `https://api.stayapi.com/v1/account/usage`, `/v1/booking/destinations/lookup` and `/v1/booking/search`. Live compatibility and fare-unit semantics require validation with the owner's actual provider accounts.

Flight booking uses a returned HTTPS booking link when supplied, otherwise an exact-route/date comparison handoff. Final price is confirmed by the external provider. Stay booking uses the returned property URL or an exact-date Booking.com search.

## Tests and practical limits

- `npm test`: offline catalog/group/date/link safety/sorting checks.
- `npm run test:ui`: Playwright UI flows with an explicitly isolated test-only native adapter, including 320/360/390/430/768 pixel widths.
- `tools/prepare-android.py`: reproduces the existing archive-plus-overlay build.
- The Actions build compiles debug and optimized release bundle and runs Android lint.

Real provider calls and real authentication cannot be certified without configured owner accounts. Guest searches still need API keys. Browser preview has no native key storage or live search. Saved items and recents are local to the phone/account; no cloud synchronization or actual booking management is claimed.

Flexible search samples dates; it does not guarantee the globally cheapest fare. India comparison currently uses major departure airports. Large airport groups can be partially scanned if the request budget is too small. Adult-only flight search is supported; child/infant fare UI is deliberately absent. Static airport data does not guarantee scheduled service or provider coverage.

## Release signing

For a signed AAB, configure GitHub secrets:

- `RELEASE_KEYSTORE_B64`: base64 of your upload keystore.
- `FARESCOUT_STORE_PASSWORD`, `FARESCOUT_KEY_ALIAS`, `FARESCOUT_KEY_PASSWORD`.

Local signing uses environment variable `FARESCOUT_KEYSTORE_PATH` plus the password/alias variables above. Keep the existing signing identity when upgrading a previously installed or published application. The build never signs a release using a debug key as a shortcut. The unsigned release bundle is validated but is not labeled submission-ready or exported as a signed AAB.

See [Play Store preparation](docs/PLAY-STORE.md) and [third-party notices](docs/THIRD-PARTY.md). The project is prepared for further release validation; it is not Play Store approved.
