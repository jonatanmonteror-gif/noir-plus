#!/usr/bin/env bash
# Genera los avatares de perfil con IA (nano-banana 2.1 vía OpenRouter), estilo 3D tipo Pixar,
# centrados y con fondo de color. Son originales (no copian a ningún personaje real ni de ninguna obra).
#
# Uso:
#   export AI_IMG_CREATOR_OPENROUTER_KEY="sk-or-..."
#   bash tools/avatars/gen_ai.sh            # genera en /tmp/avraw
# Después se rellenan esquinas blancas (si las hubiera) y se da aire con ImageMagick,
# se reescala a 256 y se copia a:
#   app/src/main/res/drawable-nodpi/av_<k>.png   y   desktop/src/main/resources/avatars/<k>.png
set -u
: "${AI_IMG_CREATOR_OPENROUTER_KEY:?Define AI_IMG_CREATOR_OPENROUTER_KEY}"
S="$(dirname "$0")/../../.ai-image-creator/generate-image.py"   # ajusta a tu ruta del script de la skill
OUT="${1:-/tmp/avraw}"; mkdir -p "$OUT"

STYLE="3D rendered character avatar, soft glossy Pixar-like style, soft studio lighting, friendly and cute, front-facing head-and-shoulders portrait, centered, the character occupies about the middle two thirds of the frame with comfortable even margins on all sides so it has room to breathe and is never cropped by a circular mask, subject fully inside a central safe circle, slightly zoomed out, no text, no watermark, 1:1 square"

declare -A D=(
  [astronauta]="a friendly astronaut wearing a white space helmet with a reflective visor"
  [alien]="a cute friendly little green alien with big dark almond eyes and antennae"
  [robot]="a cute friendly robot with a rounded metallic head and glowing cyan eyes"
  [mago]="a friendly young wizard with a pointy blue starry hat"
  [detective]="a friendly detective wearing a deerstalker hat, holding a magnifying glass"
  [pirata]="a friendly pirate with a red bandana and an eyepatch"
  [ninja]="a friendly ninja wearing a dark face mask that shows only the eyes"
  [vaquero]="a friendly cowboy wearing a brown cowboy hat"
  [caballero]="a friendly knight wearing a shiny polished metal helmet"
  [guerrera]="a friendly warrior woman with a golden headband and face paint"
  [vampiro]="a friendly cute vampire with pale skin, slicked black hair and small fangs"
  [zombi]="a friendly cute green zombie with stitches, not scary"
  [fantasma]="a friendly cute white ghost with a round body"
  [calavera]="a friendly cute decorated sugar-skull character, colorful and not scary"
  [bruja]="a friendly cute witch with green skin and a purple pointy hat"
  [monstruo]="a friendly one-eyed purple fuzzy monster"
  [momia]="a friendly cute mummy wrapped in beige bandages"
  [gato]="a cute cartoon orange cat"
  [zorro]="a cute cartoon orange fox"
  [dragon]="a cute friendly red baby dragon with small horns"
  [panda]="a cute black and white panda"
  [pingui]="a cute little penguin"
  [unicornio]="a cute white unicorn with a rainbow mane and golden horn"
  [buho]="a cute brown owl with big eyes"
  [osito]="a cute brown teddy bear"
  [conejito]="a cute white bunny with long ears"
  [dino]="a cute friendly green baby dinosaur"
  [estrellita]="a cute smiling yellow star character with a face"
  [heroina]="a friendly kid superheroine wearing an eye mask and a cape"
  [heroe]="a friendly kid superhero wearing a blue eye mask and a red cape"
  [villano]="a playful cartoon supervillain wearing a dark mask and a sly grin, not scary"
)
declare -A BG=(
  [astronauta]="deep blue" [alien]="teal" [robot]="slate blue" [mago]="violet"
  [detective]="teal" [pirata]="turquoise" [ninja]="teal" [vaquero]="teal"
  [caballero]="steel blue" [guerrera]="teal" [vampiro]="violet" [zombi]="violet"
  [fantasma]="teal" [calavera]="teal" [bruja]="teal" [monstruo]="coral pink"
  [momia]="teal" [gato]="teal" [zorro]="teal" [dragon]="teal"
  [panda]="teal" [pingui]="teal" [unicornio]="violet" [buho]="teal"
  [osito]="teal" [conejito]="teal" [dino]="orange" [estrellita]="teal"
  [heroina]="turquoise" [heroe]="orange" [villano]="violet"
)

for k in "${!D[@]}"; do
  uv run python "$S" --allow-external-output -o "$OUT/$k.png" -m nano-banana-2.1 -a 1:1 -s 1K \
    -p "${D[$k]}, ${STYLE}, on a solid vibrant ${BG[$k]} background (never white)" \
    >"$OUT/$k.log" 2>&1 && echo "OK $k" || echo "ERR $k"
done
