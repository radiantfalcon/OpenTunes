"""Offline integration tests with the packaged Rust executable and real FFmpeg."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import wave

with tempfile.TemporaryDirectory() as folder:
    root = Path(folder)
    tools = root / "bin"
    tools.mkdir()
    exe = Path(sys.argv[1]).resolve()
    provider = tools / "yt-dlp"
    provider.write_text("""#!/usr/bin/env python3
import json, sys, shutil
from pathlib import Path
root = Path(__file__).resolve().parent.parent
args = sys.argv
assert '--no-warnings' not in args
assert args[args.index('--extractor-retries') + 1] == '0'
if '--flat-playlist' in args:
    if args[-1].startswith('ytsearch'):
        if (root/'mode').read_text() == 'fallback' and args[-1]=='ytsearch6:Example':
            for key, artist in [('WRONGWRONGW','Other'), ('01234567890','Artist'), ('ABCDEFGHIJK','Artist')]:
                print(json.dumps(dict(id=key,title='Example',uploader=artist,duration=1)))
    else:
        print((root/'listing').read_text())
    sys.exit()
key = args[-1].split('=')[-1]
log = root/'order'
first = not log.exists() or key not in log.read_text()
with log.open('a') as f:
    print(key, file=f)
mode = (root/'mode').read_text()
if mode == 'mixed':
    if key.startswith('a') and first:
        sys.exit('connection reset')
    if key.startswith('b'):
        sys.exit('WARNING: HTTP Error 429: Too Many Requests\\nERROR: This video is unavailable')
    if key.startswith('c'):
        sys.exit('Sign in to confirm you are not a bot')
if mode == 'restricted':
    sys.exit('Sign in to confirm your age')
if mode == 'fallback' and key == 'abcdefghijk':
    sys.exit('Sign in to confirm you are not a bot')
path = Path(args[args.index('-o')+1])
if mode == 'fallback' and key == '01234567890':
    path.write_bytes(b'broken')
else:
    shutil.copy(root/('long.wav' if mode=='corrupt' else 'tone.opus'),path)
print(json.dumps(dict(filepath=str(path.resolve()),id=key,duration=12 if mode=='corrupt' else 1)))
""")
    provider.chmod(0o755)
    (tools / "curl").write_text("#!/bin/sh\nexit 1\n")
    (tools / "curl").chmod(0o755)
    env = dict(os.environ, PATH=str(tools) + os.pathsep + os.environ["PATH"],
               OPENTUNES_CONFIG=str(root / "test.json"))
    mode = root / "mode"
    listing = root / "listing"
    log = root / "order"
    original = dict(title="Example", uploader="Artist", id="abcdefghijk", duration=1)
    listing.write_text(json.dumps(original))
    request = [exe, "--no-lyrics", "-f", "opus", "-o", root / "out",
               "https://www.youtube.com/playlist?list=PL1234567890"]
    with wave.open(str(root/'tone.wav'), "wb") as w:
        w.setparams((1, 2, 8000, 0, "NONE", ""))
        w.writeframes(bytes(16000))
    subprocess.run(["ffmpeg", "-loglevel", "error", "-i", root/'tone.wav', root/'tone.opus'], check=True)
    # Exercise multiple ranges, expiry after the first chunk, and validation
    # of refreshed media before any bytes are appended.
    with wave.open(str(root/'long.wav'), "wb") as w:
        w.setparams((2, 2, 48000, 0, "NONE", ""))
        w.writeframes(bytes(192000 * 12))
    (tools / "curl").write_text("""#!/usr/bin/env python3
import json, sys
from pathlib import Path
root = Path(__file__).resolve().parent.parent
args = sys.argv
media = (root/'long.wav').read_bytes()
marker = root/'expired'
mode = (root/'mode').read_text()
if '/youtubei/v1/player?' in args[-1]:
    changed = (root/'mode').read_text() == 'changed' and marker.exists()
    print(json.dumps(dict(playabilityStatus=dict(status='OK'),
        videoDetails=dict(videoId='abcdefghijk',lengthSeconds='12'),
        streamingData=dict(adaptiveFormats=[dict(itag=140,contentLength=None if mode=='unknown' else str(len(media)),
            mimeType='audio/mp4',bitrate=128000,lastModified='2' if changed else '1',
            url='https://cdn.googlevideo.com/' + ('new' if marker.exists() else 'original'))]))))
elif '--range' in args:
    a,b = map(int, args[args.index('--range')+1].split('-'))
    with (root/'ranges').open('a') as log:
        print(a,file=log)
    if mode=='whole' and a:
        sys.exit('connection reset')
    if mode=='corrupt':
        media=bytes(len(media))
    if a and args[-1].endswith('original'):
        marker.touch()
        sys.exit('curl: (22) The requested URL returned error: 410')
    Path(args[args.index('-D')+1]).write_text(f'Content-Range: bytes {a}-{b}/{len(media)}')
    sys.stdout.buffer.write(media[a:b+1])
elif args[-1].startswith('https://cdn.googlevideo.com/') and mode in ('whole','unknown'):
    Path(args[args.index('-o')+1]).write_bytes(media)
else:
    sys.exit(1)
""")
    listing.write_text(json.dumps(dict(original, duration=12)))
    mode.write_text("changed")
    check = [exe,"--no-lyrics","--exact-uploads","-f","opus","-o",root/"direct",request[-1]]
    failed = subprocess.run(check, env=env, capture_output=True, timeout=12)
    assert failed.returncode and not list((root/"direct").rglob("*.opus")), failed
    (root/"ranges").unlink()
    (root/"expired").unlink()
    log.unlink(missing_ok=True)
    mode.write_text("direct")
    downloaded = subprocess.run(check, env=env, capture_output=True, timeout=12)
    assert downloaded.returncode == 0 and not log.exists(), downloaded
    assert (root/"ranges").read_text().splitlines() == ["0","1048576","1048576","2097152"]
    assert (root/"direct/Artist - Example.opus").is_file()
    for scenario in ("whole","unknown","corrupt"):
        mode.write_text(scenario)
        (root/"ranges").unlink(missing_ok=True)
        run = subprocess.run([*check,"--overwrite"],env=env,capture_output=True,timeout=12)
        assert run.returncode == 0, run
        if scenario=="unknown":
            assert not (root/"ranges").exists()
        if scenario=="corrupt":
            assert log.read_text().splitlines()==[original["id"]]
            log.unlink()
        else:
            assert not log.exists()
    (tools / "curl").write_text("#!/bin/sh\nexit 1\n")
    listing.write_text(json.dumps(original))
    mode.write_text("fallback")
    strict = subprocess.run([*request, "--exact-uploads"], env=env, capture_output=True, timeout=15)
    assert strict.returncode != 0 and log.read_text().splitlines() == [original['id']], strict
    log.unlink()
    run = subprocess.run(request, env=env, capture_output=True, timeout=15)
    assert run.returncode == 0 and b"Saved matched upload" in run.stdout, run
    assert log.read_text().splitlines() == ['abcdefghijk','01234567890','ABCDEFGHIJK']
    previous = root / "out/Artist - Example.opus"
    listing.write_text(json.dumps(dict(original, id="01234567890")))
    mode.write_text("restricted")
    before = previous.read_bytes()
    failed = subprocess.run(request, env=env, capture_output=True, timeout=15)
    assert failed.returncode != 0 and previous.read_bytes() == before, failed
    mode.write_text("success")
    repaired = subprocess.run(request, env=env, capture_output=True, timeout=15)
    assert repaired.returncode == 0 and b"Repaired" in repaired.stdout, repaired
    assert next(previous.parent.glob(".previous-*")).read_bytes() == before
    repeated = subprocess.run(request, env=env, capture_output=True, timeout=15)
    assert b"Already saved" in repeated.stdout, repeated

    # The first job times out once. An HTTP 429 and a verification request
    # must not stall the remaining songs or block the first job's retry.
    ids = ["aaaaaaaaaaa", "bbbbbbbbbbb", "ccccccccccc", "ddddddddddd"]
    tracks = [dict(id=key, title=key, uploader="Test", duration=1) for key in ids]
    mode.write_text("mixed")
    log.unlink()
    listing.write_text("\n".join(map(json.dumps, tracks)))
    mixed = subprocess.run([*request, "-c", "1"], env=env, capture_output=True, timeout=10)
    assert mixed.returncode != 0, mixed
    assert (root / 'order').read_text().splitlines() == [*ids, ids[0]], mixed.stderr
    assert mixed.stdout.count(b"Saved") == 2, mixed
    assert b"429" in mixed.stderr and b"verification" in mixed.stderr, mixed.stderr
    assert b"2 download(s)" in mixed.stderr, mixed.stderr

    # Exercise Shift+D on a restored queue, retries, queue persistence and subsequent downloads
    # without touching host settings or contacting a provider.
    import fcntl
    import pty
    import select
    import struct
    import termios
    import time

    config = Path(env["OPENTUNES_CONFIG"])
    (root / "order").unlink()
    new_dir = root / "interactive"
    jobs = [dict(title=key, artist="Test", seconds=1,
                 video=f"https://www.youtube.com/watch?v={key}") for key in ids]
    config.write_text(json.dumps(dict(held_downloads=jobs, dir=str(new_dir), format="opus",
                                      workers=1, lyrics=False)))
    master, slave = pty.openpty()
    fcntl.ioctl(slave, termios.TIOCSWINSZ, struct.pack("HHHH", 32, 130, 0, 0))
    proc = subprocess.Popen([exe], stdin=slave, stdout=slave, stderr=slave,
                            env=dict(env, TERM="xterm-256color", OPENTUNES_GRAPHICS="blocks"))

    def drain(seconds):
        end = time.monotonic() + seconds
        while time.monotonic() < end:
            if select.select([master], [], [], 0.02)[0]:
                os.read(master, 65536)

    try:
        drain(.25)
        os.write(master, b"D")
        deadline = time.monotonic() + 8
        while not (new_dir / f"Test - {ids[0]}.opus").exists():
            assert time.monotonic() < deadline, "TUI queue did not reach the retry"
            drain(.05)
        drain(.2)
        os.write(master, b"q")
        drain(.25)
        assert proc.wait(timeout=2) == 0
        saved = json.loads(config.read_text())
        assert not saved.get("held_downloads")
        assert [s["title"] for s in saved["failed_downloads"]] == ids[1:3]
        assert (root / "order").read_text().splitlines() == [*ids, ids[0]]
    finally:
        if proc.poll() is None:
            proc.kill()
            proc.wait()
        os.close(master)
        os.close(slave)
