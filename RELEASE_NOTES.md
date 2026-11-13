# Shirowa v0.3.0

## Added
- Download a chapter for offline reading by pasting one HTTPS image URL per line.
- Downloaded pages are stored in app-private storage and registered as a normal chapter in the local Room database.
- Sequential downloads show page progress and can be cancelled; partial chapter files are removed on failure or cancellation.
- Download limits: 500 pages per chapter and 100 MB per page.

## Notes
- This release does not include online source adapters. URLs must be supplied by the user from a provider they are authorized to use.
- A release APK has not been built or device-tested by the project environment. The GitHub release script attaches the source archive; it attaches an APK only if a release APK already exists at `app/build/outputs/apk/release/app-release.apk`.
- Total chapter download limit: 1 GB.
