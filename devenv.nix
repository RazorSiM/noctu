{ pkgs, ... }:
{
  android = {
    enable = true;
    platforms.version = [ "36" ];
    buildTools.version = [ "36.0.0" ];
    emulator.enable = false;
    systemImages.enable = false;
    ndk.enable = false;
  };

  languages.java = {
    enable = true;
    jdk.package = pkgs.openjdk21;
    gradle.enable = true;
  };
}
