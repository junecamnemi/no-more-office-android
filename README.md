# No More Office for Android 0.4.0

Source code of the Android app `com.camnemi.nomoreoffice`, licensed under AGPL-3.0 (see LICENSE).
It is a modified version of Euro-Office MobileEditors. Changes were made by CAMNEMI in December 2026.

## Upstream source (unmodified, pinned)
- https://github.com/Euro-Office/MobileEditors.git @ `5cd7198eb83254dd3a494a9dedb6dc78e1f1ea3c`
- https://github.com/Euro-Office/core.git @ `5573f44f409aeec764add5c6e0d66ea3954e8e41`
- https://github.com/Euro-Office/editors-android.git @ `a2cef592bdf4f80b0441a054fef3496a9d24e8c8`
- https://github.com/Euro-Office/editors-engine.git @ `da10b38e6be8a436390541eedb290340e3dcb3fc`
- https://github.com/Euro-Office/sdkjs.git @ `bdbfe1104ec106630f326b23acc805298a9283aa`
- https://github.com/Euro-Office/documents-app-android.git @ `ed9b03085bdba6826fe4ce04c9aae422ea64cda8`

Native libraries and the editor runtime come from the upstream release v0.1.0-alpha.1 (hashes in downloads/SHA256SUMS).

## Our changes
- `hooks.py`, `hooks2.py`, `localize.py`, `prepare.py`: patches applied to the upstream sources
- `android/generated`: the patched Kotlin sources and resources as built
- `android/src`, `shared`, `assets`: code and files we added
- `dictionaries/ko_KR`: Korean spelling dictionary, with its own licences

## Build
JDK 17, Android SDK 36, NDK 28.2.13676358, Gradle 9.3.1. Run `obtain.py`, `fetch.py apk`, `prepare.py`, then
`gradle -p android -PwithNativeCore=true -PbundleOnly bundleRelease`.
Paths starting with `D:/` in the scripts and build.gradle are from our build PC; change them to yours, and use your own signing key.

Contact: june@camnemi.com
