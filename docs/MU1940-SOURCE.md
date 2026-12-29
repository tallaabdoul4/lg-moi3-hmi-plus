# Rebuilding the HMI+ v1.3 MU1940 release

This source update reproduces the HMI+ v1.3 Final r3 USB archive from pinned inputs. No factory firmware files are stored in this repository.

Required inputs:

- The HMI+ USB99 full ZIP, SHA-256 `96d96e180ca58432e7dc3cfa76222860a75b75a12333041f2821642c8715d23f`.
- A stock MU1940 (`H42.325.78`) dump and a stock MU1989 reference dump. `prepare_mu1940.py` verifies the relevant HMI, Android Auto, receiver, SmartLink and service hashes before building.
- `mute_guard.py` from lonsdaleite's `lg-moi3-fixes` v1.3.0 `src` directory, SHA-256 `2b0e840e08c429f202416f258e5c96932572a5da13252dfb00b0c4b02fd1e080`. Its upstream source is supplied as a separate pinned build input; this repository does not relicense it.
- Python 3 and a JDK with Java 8 `--release` support. The exact build was verified in the `MOI3-USB48` ARM test environment.

From the repository root, run the public build script:

```sh
python3 Tools/hmi-oncar/usb_install/build_v1_3.py \
  --dump /path/to/MU1940/DUMP \
  --reference-dump /path/to/MU1989/DUMP \
  --base /path/to/HMIPlus-1.3-MOI3-1988-1989-USB99-final.zip \
  --reconnect-guard /path/to/lg-moi3-fixes-v1.3.0/src/mute_guard.py \
  --out build/HMIPlus-v1.3-Final
```

The script runs the pinned candidate and finalization steps, checks all 86 ZIP members against `v1.3-release-manifest.json`, and writes a matching `.sha256` file. It is safe to rerun when its previous output passes the same checks.

Expected candidate SHA-256 in the verified `MOI3-USB48` environment: `0ce9d83b4c8852fa57a1164ec388e3ec11b72a710c756c65eea5c39e0c218146`.

The published Windows-sealed ZIP SHA-256 is `e5e7c03af375c0acf0acd0deee8b578b87c6b13709335bee0cdf65c5a1370c91`. ZIP compression bytes can differ between Python/zlib platforms; the script verifies every file's content and reports the actual ZIP checksum for its output.

The finalization step adds the `HMI+/Startscreen` and `HMI+/Resources` folders through regular README members, and makes MU1940 inventory compatible with the earlier MU1988/MU1989 Settings updater. It preserves the other USB99 payload members. The final ZIP's public filename may differ without changing its bytes; generate a matching `.sha256` sidecar for the filename you publish.
