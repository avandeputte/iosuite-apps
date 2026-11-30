#!/bin/sh
# Makes the key every published ioWall build is signed with, and puts it in the repository's secrets
# (IOWALL_KEYSTORE, IOWALL_KEYSTORE_PASSWORD), where .github/workflows/iowall.yml reads it. Run it once, on a computer
# with a JDK (keytool) and the GitHub CLI signed in; keep the file it leaves (iowall.jks) and its password somewhere
# safe: a build signed with another key does not install over one already on a tablet.
set -eu
repo="${1:-avandeputte/iosuite-apps}"
out="${2:-iowall.jks}"
[ -e "$out" ] && { echo "$out is already there; move it away first" >&2; exit 1; }
pass="$(LC_ALL=C tr -dc 'A-Za-z0-9' < /dev/urandom | head -c 32)"
keytool -genkeypair -keystore "$out" -storetype JKS -alias iowall -keyalg RSA -keysize 4096 -validity 20000 \
  -storepass "$pass" -keypass "$pass" -dname "CN=ioWall"
base64 < "$out" | tr -d '\n' | gh secret set IOWALL_KEYSTORE --repo "$repo"
printf '%s' "$pass" | gh secret set IOWALL_KEYSTORE_PASSWORD --repo "$repo"
echo "Done. The keystore is $out and its password is: $pass"
