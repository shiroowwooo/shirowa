Shirowa v1.5.0 - Termux source release and APK build

Requirements in Termux:
  pkg update
  pkg install git gh zip unzip
  termux-setup-storage
  gh auth login


From the existing checkout, extract the v1.5.0 source archive into ~/projects,
not over a directory that contains valuable uncommitted changes. Keep the existing
.git directory when updating a checkout.


Do not publish this milestone until you have built and tested it on your device
and confirmed that it works. After that confirmation, the source can be pushed
and tagged and the GitHub Actions APK workflow can be run:


  cd ~/projects/shirowa
  bash scripts/termux-release.sh v1.5.0


The workflow uses GitHub Actions with JDK 17, Android SDK 35, and Gradle 8.11.1.
The resulting APK is debug-signed and intended for testing. No APK is included
in the source ZIP. The source ZIP is not an installable Android application.

