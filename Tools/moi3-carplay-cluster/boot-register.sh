#!/bin/sh
# Run the release's existing AA registration, including recovery, first.
set -eu
TMPDIR=/run
export TMPDIR
cluster=${0%/*}
preflight=/run/hmiplus/carplay-recovery.ok
rm -f "$preflight"
HMIPLUS_CARPLAY_PREFLIGHT=1 /bin/sh "$cluster/boot-register-map.sh" "$@"
release=${cluster%/cluster}
case "$release" in /vw/hmiplus/releases/*) ;; *) exit 0;; esac
case "${release#/vw/hmiplus/releases/}" in ''|*[!A-Za-z0-9-]*) exit 0;; esac
[ ! -L "$release" ] && [ ! -L "$cluster" ] && [ -f "$cluster/COMPATIBLE" ] || exit 0
[ "$(cat /run/hmiplus/release)" = "$release" ] || exit 0
[ -f "$preflight" ] && [ ! -L "$preflight" ] && grep -Fqx "$release" "$preflight" || exit 0
grep -Fqx "allow $release" /run/hmiplus/boot-health.gate || exit 0
(cd "$cluster" && sha256sum -c SHA256SUMS) || { echo 'CARPLAY_SKIPPED cluster checksum'; exit 0; }
python -B "$cluster/activate.py" --check || { echo 'CARPLAY_SKIPPED unknown firmware'; exit 0; }

# A managed upgrade is staged by the previous release's installer, which
# treated these new payload names as libraries.
for worker in "$cluster/carplay-supervisor" "$cluster/carplay-sender" "$cluster/carplay-tile"; do
    [ -f "$worker" ] && [ ! -L "$worker" ] || exit 1
    chmod 755 "$worker"
    chsmack -a common::bin "$worker"
done

# Do not start or restart any phone service. This service also serializes
# source changes while no phone is connected, independent of AA's lifetime.
unit=hmiplus-carplay-cluster.service
mkdir -p /run/systemd/system
tmp=$(mktemp /run/systemd/system/.carplay.XXXXXX)
trap 'rm -f "$tmp"' EXIT
cat >"$tmp" <<EOF
[Unit]
Description=HMI+ cluster map selection and CarPlay
[Service]
Type=simple
RuntimeDirectory=hmiplus-carplay
WorkingDirectory=$cluster
Environment=XDG_RUNTIME_DIR=/run/platform/weston WAYLAND_DISPLAY=wayland-0
ExecStart=$cluster/carplay-supervisor
ExecStopPost=$cluster/carplay-supervisor --restore
Restart=on-failure
RestartSec=3s
TimeoutStopSec=35s
KillMode=mixed
EOF
chmod 644 "$tmp"
mv "$tmp" "/run/systemd/system/$unit"
systemctl daemon-reload
systemctl start --no-block "$unit"
