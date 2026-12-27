#!/bin/sh
# One-line installer for the OpenTunes terminal player (Linux and macOS).
# Usage: curl -fsSL https://raw.githubusercontent.com/radiantfalcon/OpenTunes/main/cli/install.sh | sh
set -eu

REPO="radiantfalcon/OpenTunes"
TAG="${OPENTUNES_RELEASE_TAG:-cli-latest}"
INSTALL_DIR="${OPENTUNES_HOME:-$HOME/.local/share/opentunes}"
BIN_DIR="${OPENTUNES_BIN_DIR:-$HOME/.local/bin}"
BASE_URL="https://github.com/$REPO/releases/download/$TAG"

say() {
    printf '%s\n' "$*"
}

die() {
    printf 'opentunes-install: %s\n' "$*" >&2
    exit 1
}

need_cmd() {
    command -v "$1" >/dev/null 2>&1 || die "required command not found: $1"
}

verify_sha256() {
    file="$1"
    name="$2"
    sums="$3"
    expected=$(awk -v target="$name" '$2 == target || $2 == ("*" target) { print $1; exit }' "$sums")
    [ -n "$expected" ] || return 0
    if command -v sha256sum >/dev/null 2>&1; then
        actual=$(sha256sum "$file" | awk '{ print $1 }')
    elif command -v shasum >/dev/null 2>&1; then
        actual=$(shasum -a 256 "$file" | awk '{ print $1 }')
    else
        say "Warning: neither sha256sum nor shasum found; skipping checksum verification."
        return 0
    fi
    [ "$actual" = "$expected" ] || die "checksum mismatch for $name (expected $expected, got $actual)"
    say "Checksum verified for $name."
}

need_cmd uname
need_cmd curl
need_cmd tar

os_raw=$(uname -s)
arch_raw=$(uname -m)

case "$os_raw" in
    Linux) os="linux" ;;
    Darwin) os="macos" ;;
    *) die "unsupported OS: $os_raw (Windows users should run cli/install.ps1 in PowerShell)" ;;
esac

case "$arch_raw" in
    x86_64|amd64) arch="x86_64" ;;
    arm64|aarch64) arch="aarch64" ;;
    *) die "unsupported architecture: $arch_raw" ;;
esac

asset="opentunes-${os}-${arch}.tar.gz"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

mkdir -p "$BIN_DIR" "$(dirname "$INSTALL_DIR")"

installed_prebuilt=0
say "Downloading $asset from $REPO ($TAG)..."
if curl -fLsS "$BASE_URL/$asset" -o "$tmp/$asset"; then
    if curl -fLsS "$BASE_URL/SHA256SUMS.txt" -o "$tmp/SHA256SUMS.txt" 2>/dev/null; then
        verify_sha256 "$tmp/$asset" "$asset" "$tmp/SHA256SUMS.txt"
    fi
    rm -rf "$tmp/extract"
    mkdir -p "$tmp/extract"
    tar xzf "$tmp/$asset" -C "$tmp/extract"
    [ -d "$tmp/extract/opentunes" ] || die "archive did not contain an opentunes/ directory"
    rm -rf "$INSTALL_DIR"
    mv "$tmp/extract/opentunes" "$INSTALL_DIR"
    if [ -x "$INSTALL_DIR/run" ]; then
        ln -sf "$INSTALL_DIR/run" "$BIN_DIR/opentunes"
    else
        [ -x "$INSTALL_DIR/bin/opentunes" ] || die "opentunes binary missing from archive"
        ln -sf "$INSTALL_DIR/bin/opentunes" "$BIN_DIR/opentunes"
    fi
    installed_prebuilt=1
elif command -v cargo >/dev/null 2>&1; then
    say "Prebuilt archive $asset is unavailable; building from source with cargo..."
    cargo install --locked --git "https://github.com/$REPO.git" opentunes --root "$INSTALL_DIR"
    ln -sf "$INSTALL_DIR/bin/opentunes" "$BIN_DIR/opentunes"
else
    die "could not download $asset and cargo is not installed. See https://github.com/$REPO/blob/main/cli/README.md"
fi

# On Linux x86_64 the release archive already bundles FFmpeg and yt-dlp via $INSTALL_DIR/run.
if [ ! -x "$INSTALL_DIR/run" ]; then
    missing=""
    for tool in ffmpeg yt-dlp; do
        command -v "$tool" >/dev/null 2>&1 || missing="$missing $tool"
    done
    if [ -n "$missing" ]; then
        if [ "$os" = "macos" ] && command -v brew >/dev/null 2>&1; then
            say "Installing missing media tools with Homebrew:$missing"
            # shellcheck disable=SC2086
            brew install $missing || say "Warning: Homebrew could not install:$missing"
        else
            say "Missing runtime tools:$missing"
            if [ "$os" = "macos" ]; then
                say "Install them with: brew install$missing"
            else
                say "Install them with your package manager (for example: sudo apt install ffmpeg yt-dlp)."
            fi
        fi
    fi
elif [ "$installed_prebuilt" -eq 1 ]; then
    if ! command -v python3 >/dev/null 2>&1; then
        say "Warning: python3 is required to run the bundled yt-dlp launcher."
    fi
fi

say ""
say "Installed OpenTunes CLI to $BIN_DIR/opentunes"
case ":$PATH:" in
    *":$BIN_DIR:"*) ;;
    *)
        say "Add $BIN_DIR to your PATH:"
        say "  export PATH=\"$BIN_DIR:\$PATH\""
        ;;
esac

if [ -x "$BIN_DIR/opentunes" ]; then
    say ""
    if ! "$BIN_DIR/opentunes" --check; then
        say "Run 'opentunes --check' after installing any missing tools above."
    fi
fi
