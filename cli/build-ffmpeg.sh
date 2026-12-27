#!/bin/sh
# Run from an unpacked FFmpeg 7.1.x source directory.
set -eu
./configure --disable-autodetect --disable-everything --disable-doc \
  --disable-debug --disable-x86asm --disable-avdevice --disable-ffplay --disable-ffprobe \
  --enable-small --enable-openssl --enable-libmp3lame --enable-libopus \
  --enable-protocol=file,pipe,http,https,tcp,tls,crypto \
  --enable-demuxer=mov,matroska,ogg,mp3,aac,wav,flac,image2,jpeg_pipe,png_pipe,webp_pipe,hls,mpegts \
  --enable-parser=aac,opus,vorbis,flac,mpegaudio,mjpeg,png,webp \
  --enable-decoder=aac,opus,vorbis,mp3float,mp3,flac,pcm_s16le,pcm_s24le,pcm_f32le,mjpeg,png,webp \
  --enable-encoder=libmp3lame,libopus,aac,flac,pcm_s16le,mjpeg \
  --enable-muxer=mp3,ipod,mp4,opus,ogg,flac,wav,pcm_s16le \
  --enable-filter=aresample,aformat,volume,scale,format "$@"
make -j"${JOBS:-4}" ffmpeg
