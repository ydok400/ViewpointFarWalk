#!/usr/bin/env bash
# Builds ViewpointFarWalk.jar and installs the mod into the Zomboid mods folder.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
# Paths can be set from outside; the defaults suit a WSL setup with the game in E:\SteamLibrary.
#   PZ_DIR       the game's install folder (holds projectzomboid.jar and ZombieBuddy.jar)
#   ZOMBOID_DIR  the user data folder (C:\Users\<you>\Zomboid); found through Windows if unset
#   SIGN_KEY     Ed25519 private key (DER) for ZombieBuddy signing; the jar is left unsigned without it
#   STEAMID      SteamID64 of the signer, whose Steam profile carries the public key
PZ_DIR="${PZ_DIR:-/mnt/e/SteamLibrary/steamapps/common/ProjectZomboid}"
if [ -z "${ZOMBOID_DIR:-}" ]; then
    profile=$(cmd.exe /c 'echo %USERPROFILE%' 2>/dev/null | tr -d '\r')
    [ -n "$profile" ] || { echo "set ZOMBOID_DIR to your Zomboid user folder" >&2; exit 1; }
    ZOMBOID_DIR="$(wslpath "$profile")/Zomboid"
fi
zb="$PZ_DIR/ZombieBuddy.jar"
mods="$ZOMBOID_DIR/mods"
out="$here/build"
pz="$PZ_DIR/projectzomboid.jar"
rm -rf "$out"; mkdir -p "$out/stubs" "$out/classes" "$out/lwjgl"
# LWJGL in the game jar is Java 8 bytecode, so javac 21 can read it directly.
(cd "$out/lwjgl" && unzip -q "$pz" 'org/lwjgl/*')
javac --release 21 -nowarn -d "$out/stubs" $(find "$here/stubs" -name '*.java')
javac --release 21 -Xlint:-options -cp "$out/stubs:$out/lwjgl:$zb" -d "$out/classes" $(find "$here/src" -name '*.java')
jar="$here/mod/ViewpointFarWalk/42/media/java/client/ViewpointFarWalk.jar"
(cd "$out/classes" && jar --create --file "$jar" vpfarwalk)

# ZombieBuddy signature (doc/ModSigning.md in ZombieBuddy): Ed25519 over
# "ZBS:<SteamID64>:<lowercase hex SHA-256 of the jar>", written next to the jar as .zbs.
# The private key stays outside the project; the public key is on the Steam profile
# summary as JavaModZBS:<hex>. Without the key the jar is left unsigned.
steamid="${STEAMID:-76561198035668462}"
key="${SIGN_KEY:-$HOME/.signing/ed25519-private.der}"
rm -f "$jar.zbs"
if [ -f "$key" ]; then
    sha=$(sha256sum "$jar" | cut -d' ' -f1)
    printf 'ZBS:%s:%s' "$steamid" "$sha" > "$out/zbs-payload"
    openssl pkeyutl -sign -inkey "$key" -keyform DER -rawin -in "$out/zbs-payload" -out "$out/zbs-sig"
    openssl pkey -inform DER -in "$key" -pubout -out "$out/zbs-pub.pem"
    openssl pkeyutl -verify -pubin -inkey "$out/zbs-pub.pem" -rawin -in "$out/zbs-payload" -sigfile "$out/zbs-sig" >/dev/null
    printf 'ZBS\nSteamID64:%s\nSignature:%s\n' "$steamid" "$(xxd -p -c 256 "$out/zbs-sig")" > "$jar.zbs"
    echo "signed: $(basename "$jar").zbs"
else
    echo "no signing key at $key: jar left unsigned" >&2
fi
# The game loads the mod from its Workshop folder too, so that is the one installed copy:
# what you test is exactly what gets uploaded. The old copy in mods/ is removed.
workshop="$ZOMBOID_DIR/Workshop/ViewpointFarWalk"
target="$workshop/Contents/mods/ViewpointFarWalk"
# Windows keeps the jar locked while the game runs: check before deleting anything.
for installed in "$target/42/media/java/client/ViewpointFarWalk.jar" "$mods/ViewpointFarWalk/42/media/java/client/ViewpointFarWalk.jar"; do
    if [ -e "$installed" ] && ! { mv "$installed" "$installed.lockcheck" && mv "$installed.lockcheck" "$installed"; } 2>/dev/null; then
        echo "built, but NOT installed: close Project Zomboid first (its jar is in use), then run build.sh again" >&2
        exit 1
    fi
done
rm -rf "$mods/ViewpointFarWalk" "$target"
mkdir -p "$workshop/Contents/mods"
cp -r "$here/mod/ViewpointFarWalk" "$target"
cp "$here/workshop/preview.png" "$workshop/preview.png"
# The game's uploader writes the item's id= into workshop.txt after the first upload;
# keep it, or the next upload would make a second Workshop item.
id=$(grep -m1 '^id=' "$workshop/workshop.txt" 2>/dev/null | tr -d '\r' || true)
{ head -n1 "$here/workshop/workshop.txt"; [ -n "$id" ] && echo "$id"; tail -n +2 "$here/workshop/workshop.txt"; } > "$workshop/workshop.txt.new"
mv "$workshop/workshop.txt.new" "$workshop/workshop.txt"
echo "installed to $target${id:+ (Workshop item ${id#id=})}"
