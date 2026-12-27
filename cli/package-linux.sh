#!/bin/sh
# Produce a local Linux runtime without shipping a checkout or build cache.
set -eu
cd "$(dirname "$0")"
root=$PWD
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
out=$work/opentunes
mkdir -p "$out/bin" dist
export CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-$root/target}"
cargo build --locked --release
install -m755 "${CARGO_TARGET_DIR:-target}/release/opentunes" "$out/bin/"
cp ../LICENSE README.md "$out/"
cd "$work"
if [ "$(uname -m)" = x86_64 ]; then
    curl -fLsS https://deb.debian.org/debian/pool/main/a/alsa-plugins/libasound2-plugins_1.2.12-2+b1_amd64.deb -o alsa.deb
    sh "$root/bundle-audio.sh" "$out" alsa.deb
fi
curl -fLsS https://github.com/yt-dlp/yt-dlp/releases/download/2026.12.12/yt-dlp -o yt-dlp
curl -fLsS https://codeload.github.com/FFmpeg/FFmpeg/tar.gz/refs/tags/n7.1.5 -o ffmpeg.tar.gz
sha256sum -c <<'SUMS'
64dc23fcd1838b1c085d20b4e60c63add7d8847f93348f58f28dc91ddf9a07cf  yt-dlp
e3963a50831c985933e1a625ed566ec4c7adb5c012c34fa9f84438e1d61bdacc  ffmpeg.tar.gz
SUMS
install -m755 yt-dlp "$out/bin/"
tar xzf ffmpeg.tar.gz
cd FFmpeg-n7.1.5
sh "$root/build-ffmpeg.sh" "$@"
install -m755 ffmpeg "$out/bin/"
cp COPYING.LGPLv2.1 "$out/FFmpeg-LICENSE"
cd "$work"
cat > "$out/run" <<'LAUNCH'
#!/bin/sh
dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
export PATH="$dir/bin:$PATH"
if [ -z "${ALSA_CONFIG_PATH:-}" ] && [ -f "$dir/alsa-pulse.conf" ] &&
    [ -S "${XDG_RUNTIME_DIR:-/run/user/$(id -u)}/pulse/native" ] &&
    command -v pactl >/dev/null && pactl info >/dev/null 2>&1; then
    export ALSA_PLUGIN_DIR="$dir/alsa" ALSA_CONFIG_PATH="$dir/alsa-pulse.conf"
fi
exec "$dir/bin/opentunes" "$@"
LAUNCH
chmod +x "$out/run"
"$out/run" --check
PATH="$out/bin:$PATH" python3 -IB "$root/test-worker.py" "$out/bin/opentunes"
size=$(du -sb "$out" | cut -f1)
echo "Installed bytes: $size"
test "$size" -lt 100000000
tar czf "$root/dist/opentunes-linux-$(uname -m).tar.gz" opentunes
