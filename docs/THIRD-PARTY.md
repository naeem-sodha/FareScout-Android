# Third-party notices and sources

## Airport discovery database

`overrides/app/src/main/assets/airports.js` is a derived database from OpenFlights, licensed under the Open Database License (ODbL) 1.0. Its database contents are separate from application code. The derivative remains available in the repository under the same database license.

- Source: https://github.com/jpatokal/openflights/blob/master/data/airports.dat
- Source blob used: `02f6fa493aa6f036b4078db77cb12d5d9b116396`
- Data and license information: https://openflights.org/data
- ODbL 1.0: https://opendatacommons.org/licenses/odbl/1-0/

The catalog selects IATA-coded airport rows and retains airport name, city, country and code. City aliases are normalized for discovery. NMI and GOX were added and BOM/GOI names updated. Those airport codes were checked against the official airport websites on 3 October 2026:

- https://navimumbai.adaniairports.com/en/newsroom
- https://www.miagoaairport.com/

Presence in this static catalog does not imply an operational route or live provider support.

## Bundled artwork

The Singapore onboarding artwork and eight area illustrations were generated specifically for this project. They are illustrative depictions, not photos proving a property, itinerary or hotel amenity. Generation prompts requested cinematic Singapore sunset travel artwork and a neighborhood asset atlas covering Little India, Lavender, Bugis, Chinatown, Orchard, Marina Bay, Geylang and Sentosa. Images are bundled as compressed WebP; property results never substitute these illustrations for actual property photos.

The existing repository vector logo was reused in header/splash assets and adapted to safe-area foreground/monochrome launcher forms.

## Technical references

- Firebase native email authentication: https://firebase.google.com/docs/auth/android/password-auth
- Firebase + Google Credential Manager: https://firebase.google.com/docs/auth/android/google-signin
- Android CredentialManager Java API: https://developer.android.com/reference/androidx/credentials/CredentialManager
- Android Gradle plugin compatibility: https://developer.android.com/build/releases/agp-8-13-0-release-notes
