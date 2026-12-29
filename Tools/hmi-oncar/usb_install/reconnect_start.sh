#!/bin/sh
# Launch lonsdaleite's exact MU1988/MU1989 reconnect guard once per normal boot.
set -eu
cluster=${0%/*}
release=${cluster%/cluster}
case "$release" in /vw/hmiplus/releases/*) ;; *) exit 0 ;; esac
case "${release#/vw/hmiplus/releases/}" in ''|*[!A-Za-z0-9-]*) exit 0 ;; esac

regular(){ [ -f "$1" ] && [ ! -L "$1" ]; }
exists(){ [ -e "$1" ] || [ -L "$1" ]; }
hash(){ sha256sum "$1" | cut -d ' ' -f1; }

[ "$(id -u)" = 0 ] && [ ! -L "$release" ] && [ ! -L "$cluster" ] || exit 0
regular /run/hmiplus/release && [ "$(cat /run/hmiplus/release)" = "$release" ] || exit 0
regular /run/hmiplus/boot-health.gate &&
    grep -Fqx "allow $release" /run/hmiplus/boot-health.gate || exit 0
regular "$cluster/COMPATIBLE" && ! exists "$release/hmi/DISABLED" || exit 0
regular /vw/hmi/jar/MIBHMI-STD-H42.325.153-bin.jar || exit 0
! exists /vw/lg-moi3-fixes/mute_guard.py && ! exists /run/mute-guard.log || exit 0

audio=/lge/app_ro/audiomgnt/audiomgnt
library=/lge/app_ro/lib64/libAudioManagement.so
regular "$audio" && regular "$library" || exit 0
case "$(hash "$audio"):$(hash "$library")" in
    13d6704be7ebfef74681afc03315f3b955cdd53b7a4369031a6af77a8d07c29c:42c48344cc922ddc65597d181e8f6e3ab5cf0a35feddb4ec68bb7ec7e7bfdd99) ;;
    2e536816f257ac3e95c1b88d43c881bad3c3b461148b4716cbaf992e35541a60:f2bd2b9447343a0db17e34e78a8c86b97c662f5e32832c03b4199da0345e7460) ;;
    *) exit 0 ;;
esac
guard=$cluster/reconnect/mute_guard.py
[ ! -L "$cluster/reconnect" ] && regular "$guard" &&
    [ "$(hash "$guard")" = 2b0e840e08c429f202416f258e5c96932572a5da13252dfb00b0c4b02fd1e080 ] || exit 0

exec /usr/bin/systemd-run --no-block --unit=lg-moi3-mute-guard.service \
    --property=Nice=3 --property=RuntimeMaxSec=90s \
    /usr/bin/python2.7 -E -s -B "$guard"
