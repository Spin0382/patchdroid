# Patchdroid

Android client for the [Patch Bundle Registry](https://patch-bundles.jmancentral.com): search a bundle, read its patch list.

Kotlin, Jetpack Compose with Material 3 Expressive. No database, no DI, no navigation library: one screen, `HttpURLConnection` and `org.json` for the catalog.

## Build

Nothing is built locally; GitHub Actions builds on every push and uploads `patchdroid-debug.apk` as an artifact.

    gradle assembleDebug

## Screens

- A bottom navigation bar switches between three tabs: Apps, Bundles and All Patches.
- Search runs on submit; each tab keeps its own query and placeholder.
- Tap an app to open its bundles with a removable app filter.
- Filter bundles by format (ReVanced, Morphe, Reseam).
- Open a bundle for its patches; list-detail on tablets and foldables.
- Catalog failures show a retry action instead of an empty list.

App names come from the registry (`app_name`), not from the package name.
