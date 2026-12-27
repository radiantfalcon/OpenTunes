#!/bin/sh
set -eu
out=$1
archive=$2
echo "7e42bee0d3af0cc526ca345e45797a88cc1771ea1db098f101395d2b038d5cd0  $archive" | sha256sum -c -
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
dpkg-deb -x "$archive" "$work"
mkdir -p "$out/alsa"
cp "$work"/usr/lib/x86_64-linux-gnu/alsa-lib/libasound_module_???_pulse.so "$out/alsa/"
cp "$work/usr/share/doc/libasound2-plugins/copyright" "$out/alsa/COPYRIGHT"
cp /usr/share/common-licenses/LGPL-2.1 "$out/alsa/"
cp "$(dirname "$0")/alsa-pulse.conf" "$out/"
