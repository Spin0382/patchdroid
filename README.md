# Patchdroid

Android client for the [Patch Bundle Registry](https://patch-bundles.jmancentral.com): search a bundle, read its patch list.

Kotlin, Jetpack Compose with Material 3 Expressive. No database, no DI, no navigation library: one screen, `HttpURLConnection` and `org.json` for the catalog.

## Build

Nothing is built locally; GitHub Actions builds on every push. The workflow decodes
`secrets.KEYSTORE_BASE64` into `keystore.jks`, runs `gradle assembleRelease` (signed with
`KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`) and uploads the APK as an artifact.
Without the keystore the release build runs unsigned, so a fork still builds.

## Screens

- Two tabs, Apps and Bundles.
- Search runs on submit; each tab keeps its own query and placeholder.
- Tap an app to open its bundles. Tap a bundle to expand it in place and read its patches.
- Filter bundles by format (ReVanced, Morphe, Reseam).
- Lists come from a 6-hour cache first, so the app opens without a network.

App names come from the registry (`app_name`), not from the package name.
