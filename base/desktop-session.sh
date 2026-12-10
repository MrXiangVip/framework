#!/usr/bin/env bash
# Keep independent framework processes in one coordinate space on WSLg/RAIL.
set -euo pipefail
SESSION_BASE="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
mode=auto
windowed=false
size=1280x800
while [[ $# -gt 0 ]]; do
    case "$1" in
        --mode) mode="${2:?Missing desktop mode}"; shift 2 ;;
        --windowed) windowed=true; shift ;;
        --size) size="${2:?Missing desktop size}"; shift 2 ;;
        --) shift; break ;;
        *) echo "Unknown desktop-session option: $1" >&2; exit 2 ;;
    esac
done
[[ $# -gt 0 ]] || { echo 'Missing desktop command' >&2; exit 2; }
case "$mode" in auto|native|nested) ;; *) echo "Invalid desktop mode: $mode" >&2; exit 2 ;; esac
[[ "$size" =~ ^[1-9][0-9]{2,4}x[1-9][0-9]{2,4}$ ]] || { echo "Invalid desktop size: $size" >&2; exit 2; }
if [[ "$mode" == auto ]]; then
    mode=native
    # A Weston RAIL display does not implement a Linux desktop's global panels.
    # Detect the active server, not merely WSL: user-selected X servers remain native.
    if [[ -n "${WAYLAND_DISPLAY:-}" && -d /mnt/wslg ]] && command -v xprop >/dev/null; then
        wm_id="$(xprop -root _NET_SUPPORTING_WM_CHECK 2>/dev/null | sed -n 's/.*window id # \(0x[0-9a-fA-F]*\).*/\1/p')"
        if [[ -n "$wm_id" ]] && xprop -id "$wm_id" _NET_WM_NAME 2>/dev/null | grep -q 'Weston WM'; then
            mode=nested
        fi
    fi
fi
if [[ "$mode" == native ]]; then
    source "$SESSION_BASE/input-method.sh"
    exec "$@"
fi
if ! command -v Xephyr >/dev/null; then
    # Nested desktop is unavailable; degrade to the display the caller already has
    # instead of failing a build that is otherwise complete.
    echo 'Xephyr not found, falling back to the native display.' >&2
    echo 'Install it for a nested desktop: sudo apt install xserver-xephyr' >&2
    source "$SESSION_BASE/input-method.sh"
    exec "$@"
fi
if ! command -v setsid >/dev/null; then
    echo 'Full desktop mode requires setsid (util-linux).' >&2
    exit 1
fi
session_dir="$(mktemp -d "${TMPDIR:-/tmp}/framework-desktop.XXXXXXXX")"
server_pid=''
app_pid=''
cleanup() {
    trap - EXIT INT TERM
    if [[ -n "$app_pid" ]]; then kill -TERM -- "-$app_pid" 2>/dev/null || true; fi
    if [[ -n "$server_pid" ]]; then kill "$server_pid" 2>/dev/null || true; fi
    [[ -z "$app_pid" ]] || wait "$app_pid" 2>/dev/null || true
    [[ -z "$server_pid" ]] || wait "$server_pid" 2>/dev/null || true
    rm -rf -- "$session_dir"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
server_args=(-br -noreset -nolisten tcp -resizeable -screen "$size" -title 'Framework Desktop' -displayfd 3)
if ! "$windowed"; then server_args+=(-fullscreen); fi
Xephyr "${server_args[@]}" 3>"$session_dir/display" >"$session_dir/server.log" 2>&1 &
server_pid=$!
ready=false
for ((attempt=0; attempt<100; attempt++)); do
    if [[ -s "$session_dir/display" ]]; then ready=true; break; fi
    if ! kill -0 "$server_pid" 2>/dev/null; then break; fi
    sleep 0.1
done
if ! "$ready"; then cat "$session_dir/server.log" >&2; echo 'Nested desktop failed to start' >&2; exit 1; fi
read -r display_number < "$session_dir/display"
[[ "$display_number" =~ ^[0-9]+$ ]] || { echo 'Invalid nested display number' >&2; exit 1; }
export DISPLAY=":$display_number"
# X11 clients and any app subprocesses must all target the nested server.
unset WAYLAND_DISPLAY
export FRAMEWORK_DESKTOP_SESSION=1
source "$SESSION_BASE/input-method.sh"
echo "Framework desktop: $DISPLAY (independent SystemUI, Launcher and application processes)"
setsid "$@" &
app_pid=$!
# Closing the desktop or exiting the runtime tears down the entire session.
set +e
wait -n "$server_pid" "$app_pid"
result=$?
set -e
exit "$result"
