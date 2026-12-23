#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)"
OUT="$ROOT/doc/architecture/framework-architecture.mp4"
FONT="$ROOT/base/res/fonts/NotoSansCJKsc-Regular.otf"
TMP="$(mktemp -d "$ROOT/doc/architecture/video.XXXXXX")"
trap 'rm -rf "$TMP"' EXIT
# Each chapter is a six-second diagram. The moving green dot is the active call/data path.
chapters=(
  '系统启动|app_process|ZygoteInit|DesktopProcess|SystemServer|AMS / PMS|Launcher'
  '打开应用|Launcher|AMS|PMS|Zygote|ActivityThread|ViewRootImpl / X11'
  '界面绘制|View 状态|FrameClock|ViewRootImpl|Canvas|BufferedImage|X11 窗口'
  '相机预览|CameraView|CameraManager|CameraService|V4L2 HAL|V4L2 驱动|预览帧'
  '点击拍照|Capture|最新预览帧|后台线程|ImageIO JPEG|照片文件|界面反馈'
)
for idx in "${!chapters[@]}"; do
  IFS='|' read -r title n1 n2 n3 n4 n5 n6 <<<"${chapters[$idx]}"
  # escape text for ffmpeg drawtext
  esc(){ printf '%s' "$1" | sed "s/[\\:'%]/\\\\&/g"; }
  T=$(esc "$title"); A=$(esc "$n1"); B=$(esc "$n2"); C=$(esc "$n3"); D=$(esc "$n4"); E=$(esc "$n5"); F=$(esc "$n6")
  filter="color=c=0b1018:s=1280x720:r=30:d=6,drawbox=x=0:y=0:w=1280:h=720:color=15293b@0.32:t=fill,drawtext=fontfile='$FONT':text='FRAMEWORK / CODE IN MOTION':fontcolor=73e1c0:fontsize=18:x=70:y=52,drawtext=fontfile='$FONT':text='$T':fontcolor=edf4fd:fontsize=38:x=70:y=92,drawtext=fontfile='$FONT':text='调用链与数据流 · 光点表示当前步骤':fontcolor=94a5b9:fontsize=18:x=72:y=150"
  xs=(70 300 530 760 990 1160)
  names=("$A" "$B" "$C" "$D" "$E" "$F")
  for j in {0..5}; do
    x=${xs[$j]}; text=${names[$j]}; text=$(esc "$text")
    filter+=",drawbox=x=$x:y=310:w=170:h=90:color=172231@1:t=fill,drawbox=x=$x:y=310:w=170:h=90:color=334155@1:t=3,drawtext=fontfile='$FONT':text='$text':fontcolor=edf4fd:fontsize=19:x=$((x+12)):y=345"
    if [ $j -lt 5 ]; then
      x2=$((x+170)); filter+=",drawbox=x=$x2:y=353:w=60:h=4:color=527668@1:t=fill"
    fi
  done
  filter+=",drawtext=fontfile='$FONT':text='$(esc "第 $((idx+1)) / ${#chapters[@]} 章")':fontcolor=94a5b9:fontsize=16:x=70:y=650,drawbox=x='70+mod(t*260\\,1150)':y=535:w=14:h=14:color=73e1c0@1:t=fill,drawtext=fontfile='$FONT':text='$(esc "项目架构演示")':fontcolor=6e8199:fontsize=15:x=1040:y=650"
  ffmpeg -hide_banner -loglevel error -y -f lavfi -i "$filter" -c:v libx264 -pix_fmt yuv420p -preset medium -crf 20 "$TMP/$idx.mp4"
done
printf "file '%s'\n" "$TMP"/*.mp4 > "$TMP/list.txt"
ffmpeg -hide_banner -loglevel error -y -f concat -safe 0 -i "$TMP/list.txt" -c copy "$OUT"
echo "$OUT"
