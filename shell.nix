# Entorno para compilar: nix-shell --run "gradle assembleDebug"
let
  pkgs = import <nixpkgs> {
    config = {
      allowUnfree = true;
      android_sdk.accept_license = true;
    };
  };
  buildTools = "35.0.0";
  sdk = (pkgs.androidenv.composeAndroidPackages {
    platformVersions = [ "35" ];
    buildToolsVersions = [ buildTools ];
  }).androidsdk;
  sdkRoot = "${sdk}/libexec/android-sdk";
in
pkgs.mkShell {
  packages = [ pkgs.jdk17 pkgs.gradle_8 pkgs.android-tools ];
  JAVA_HOME = pkgs.jdk17.home;
  ANDROID_HOME = sdkRoot;
  # El aapt2 que baja Gradle no arranca en NixOS: se usa el del SDK.
  GRADLE_OPTS = "-Dorg.gradle.project.android.aapt2FromMavenOverride=${sdkRoot}/build-tools/${buildTools}/aapt2";
}
