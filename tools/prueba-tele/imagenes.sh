#!/bin/bash
# Fotos y logos inventados para la portada (se crean en la carpeta actual)
ffmpeg -v error -y -f lavfi -i "mandelbrot=s=1280x720:start_scale=0.02:start_x=-0.743643:start_y=-0.131825" -frames:v 1 -q:v 4 b0.jpg
ffmpeg -v error -y -f lavfi -i "mandelbrot=s=1280x720:start_scale=1.6" -frames:v 1 -q:v 4 b1.jpg
ffmpeg -v error -y -f lavfi -i "mandelbrot=s=1280x720:start_scale=0.3:start_x=-1.25:start_y=-0.05" -frames:v 1 -q:v 4 b2.jpg
ffmpeg -v error -y -f lavfi -i "testsrc2=s=1280x720" -frames:v 1 -q:v 4 b3.jpg
F=$(fc-list | grep -i "DejaVuSans-Bold.ttf" | cut -d: -f1 | head -1)
convert -background none -fill white ${F:+-font "$F"} -pointsize 110 -interline-spacing -30 label:'EL ULTIMO\nLOBO' l0.png
convert -background none -fill '#e8b04f' ${F:+-font "$F"} -pointsize 90 label:'CIUDAD SOMBRA' l1.png
convert -background none -fill black ${F:+-font "$F"} -pointsize 120 label:'NEGRO' l2.png
ls -la b?.jpg l?.png
