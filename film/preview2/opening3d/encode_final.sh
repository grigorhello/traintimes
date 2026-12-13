#!/bin/bash
# usage: encode_final.sh <opening frames dir> <body.mp4> <out.mp4> [body frame to hold on = 6] [hold frames = 12]
# The opening's frames (RGB) and the body (already H.264, kept in its own YUV) are written one after the other as raw
# frames and encoded once, in two passes, so the video lands on its bit rate (Apple asks for 10 to 12 Mbps).
# The hold between them is the body's own settled frame, repeated: the join is a cut on an identical picture.
# (ffmpeg's concat filter lost the body's first frame and shifted its times with these two inputs, hence the raw file.)
set -euo pipefail
OPEN=$1; BODY=$2; OUT=$3; K=${4:-6}; HOLD=${5:-12}
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
ffmpeg -y -v error -framerate 30 -i "$OPEN/f%04d.png" -vf "scale=out_color_matrix=bt709:out_range=tv:flags=accurate_rnd+full_chroma_int,format=yuv420p" -fps_mode passthrough -f rawvideo "$TMP/a.yuv"
ffmpeg -y -v error -i "$BODY" -vf "trim=start_frame=$K,setpts=PTS-STARTPTS,tpad=start=$((HOLD+K)):start_mode=clone,format=yuv420p" -fps_mode passthrough -f rawvideo "$TMP/b.yuv"
FRAME=$((886*1920*3/2)); NA=$(( $(stat -c %s "$TMP/a.yuv") / FRAME )); NB=$(( $(stat -c %s "$TMP/b.yuv") / FRAME ))
echo "opening frames: $NA, body frames with the hold: $NB, film: $((NA+NB)) frames = $(python3 -c "print(($NA+$NB)/30)") s"
cat "$TMP/a.yuv" "$TMP/b.yuv" > "$TMP/film.yuv"; rm "$TMP/a.yuv" "$TMP/b.yuv"
IN=(-f rawvideo -pix_fmt yuv420p -s 886x1920 -framerate 30 -color_range tv -colorspace bt709 -color_primaries bt709 -color_trc bt709 -i "$TMP/film.yuv")
COMMON=(-c:v libx264 -profile:v high -level:v 4.0 -preset slow -b:v 10800k -maxrate 12M -bufsize 20M -x264-params "aq-mode=3:deblock=-1,-1"
  -pix_fmt yuv420p -color_primaries bt709 -color_trc bt709 -colorspace bt709 -color_range tv)
ffmpeg -y -v error "${IN[@]}" "${COMMON[@]}" -pass 1 -passlogfile "$TMP/x264" -an -f null /dev/null
ffmpeg -y -v error "${IN[@]}" -f lavfi -i anullsrc=channel_layout=stereo:sample_rate=48000 -shortest \
  "${COMMON[@]}" -pass 2 -passlogfile "$TMP/x264" -c:a aac -b:a 256k -movflags +faststart "$OUT"
ffprobe -v error -show_entries stream=codec_name,profile,level,width,height,pix_fmt,r_frame_rate,avg_frame_rate,bit_rate,nb_frames,duration,channels,sample_rate,color_space,color_transfer,color_primaries,color_range,field_order -show_entries format=duration,size,bit_rate -of default=nw=1 "$OUT"
