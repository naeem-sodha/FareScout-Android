# FareScout Play Store preparation

## Prepared in the code

- Stable package `com.farescout.mobile`, version code 700 / version 7.0.0.
- Compile/target API 36, min API 23, Java 17, R8 optimized release validation.
- App label, splash, legacy/adaptive/monochrome icons, 512×512 PNG icon asset.
- Internet and connectivity permissions only in the app manifest; no location, storage, camera or contacts access is requested by FareScout. Audit the merged release manifest as well.
- Keys in Keystore-encrypted preferences, app backup disabled, passwords not persisted by JavaScript.
- Support email and WhatsApp routes, in-app data disclosure, sign-out and native account deletion.
- Screenshots exported by the browser UI check. These are previews, not evidence that provider or Firebase accounts were validated.

## Required before submission

1. Configure Firebase and verify all account flows on actual Android devices, including Google Play signing fingerprints.
2. Validate live flight/stay contracts, total price semantics, baggage fields, provider coverage, redirects and exact-date round-trip quotes using owner API keys. Record live checks separately from fixture checks.
3. Test installed APK on small and large phones, Android back, rotation, keyboard, large fonts, accessibility, network loss and process restart. Confirm release build behavior and native credential UI.
4. Configure upload signing and produce the signed release AAB. Preserve existing app signing identity if this package has already been released.
5. Host a public privacy policy and a public account-deletion request/information page. The in-app disclosure alone is insufficient.
6. Complete accurate Data Safety and content-rating forms for Firebase Authentication, provider requests and external handoffs. Do not claim no collection when authentication collects email/account information.
7. Prepare a 1024×500 feature graphic and store screenshots showing the real configured app; never publish illustrative fare quotes as real offers.
8. Set support contact, app category and listing. Verify current Play target API and other requirements in Play Console at submission time.
9. Run internal/closed testing as required by the developer account; resolve pre-launch reports and review crashes before production rollout.

## Listing draft

**Name:** FareScout

**Short description:** Find smarter flight dates and better-value stays for your next journey.

**Full description:** FareScout brings flight and accommodation discovery together. Search airports by city or name, compare one-way and round-trip journeys, explore sampled flexible dates, and shortlist stays for the same trip. Filter provider results, save quotes on your phone, and continue to external providers to confirm availability and book. Provider configuration is required for integrated live searches; final prices and booking terms are confirmed by the booking provider.

## Official submission references

- Target API: https://support.google.com/googleplay/android-developer/answer/11926878
- Account deletion: https://support.google.com/googleplay/android-developer/answer/13327111
- Graphics: https://support.google.com/googleplay/android-developer/answer/9866151
