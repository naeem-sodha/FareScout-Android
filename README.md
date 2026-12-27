# FareScout Android

An independent Android prototype for comparing travel fares and stays. It combines a compact WebView interface with a native bridge that requests provider data. It is designed to avoid inventing a price when a provider cannot return one.

## Try the app
The GitHub Actions workflow on the main branch assembles a debug APK (Android SDK 35, Java 17, Gradle 8.10.2). Look for a successful run and its APK artifact. Debug APKs are for testing, not a signed Play Store release.

- Flight search: choose airport codes, dates, cabin, passengers and nonstop preference. A valid Ignav API key is required for provider lookups; separate provider charges or eligibility may apply.
- Stay search: uses the StayAPI integration and requires its own credentials.
- A returned provider quote is not a confirmed seat, verified checkout total or reservation. The external comparison link opens a fresh search, not the specific provider's booking.
- The app stores provider keys using its native encrypted-storage implementation. Do not commit keys or real travel data in issues.
- This project does not promise live inventory without configured providers.

## Comparison rules under development
The review branch adds strict nonstop filtering on both outbound and return legs, exact route and dates, positive priced results with known currency, sorting within each currency rather than treating currencies as equivalent, and comparison links preserving requested cabin, date, passengers and nonstop preference. Cabin is requested from the provider and must be confirmed with that provider or seller before purchase.

## Build and test
The current repository reconstructs its Android base from split encoded files and overlays readable files in `overrides/` through `.github/workflows/build-apk.yml`. See the workflow for the exact reconstruction and SDK steps. This format is temporary; a future milestone is a clean conventional source tree.

```sh
node --test test/fare-safety.test.cjs
```

These tests exercise the pure comparison logic without API credentials. Android APK/device and live-provider integration require separate QA.

## Maintainer roadmap
1. Normalize the source layout and review third-party code and licenses.
2. Add fixture-driven tests for provider responses, currency semantics and cabin evidence.
3. Verify real-device APK behaviour, accessible contrast and secure credential handling.
4. Release a reproducible build and collect actual user feedback.

### Status
Early development, no verified production adoption or confirmed live premium-fare inventory. The public source is available for review; a repository-wide open-source license has not yet been established. Do not assume redistribution rights until the existing source ownership and dependency licenses have been reviewed.

## Actual interface preview

![FareScout one-way business search setup](docs/preview.jpg)

This is a real browser rendering of the flight interface, with a one-way business/nonstop selection. No fare data or API key was supplied for this preview. The browser correctly shows “Native Android bridge unavailable” when a search is attempted outside Android.
