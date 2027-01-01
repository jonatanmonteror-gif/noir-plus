#!/bin/bash
# Genera el vídeo de prueba HDR10 que lleva la app.
cd "$(dirname "$0")"
python3 hdr10.py | ffmpeg -v error -y -f rawvideo -pix_fmt yuv420p10le -s 3840x2160 -r 24 -i - \
  -c:v libx265 -preset fast -crf 22 -pix_fmt yuv420p10le -tag:v hvc1 \
  -color_primaries bt2020 -color_trc smpte2084 -colorspace bt2020nc -color_range tv \
  -x265-params "log-level=error:keyint=48:min-keyint=48:hdr10=1:repeat-headers=1:colorprim=bt2020:transfer=smpte2084:colormatrix=bt2020nc:range=limited:master-display=G(13250,34500)B(7500,3000)R(34000,16000)WP(15635,16450)L(10000000,1):max-cll=2000,300" \
  -movflags +faststart+write_colr ../../app/src/main/assets/prueba-hdr10.mp4
