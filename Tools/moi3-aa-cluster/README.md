# Android Auto cluster renderer

HMI+ 1.3 receives Android Auto's secondary navigation stream and decodes it on the head unit. The renderer fills the 1280 × 480 cluster surface from the 1280 × 720 stream. The factory encoder sends the result to the cluster. HMI+ can limit local presentation and encoder output to 10, 20 or 30 fps. A change to the frame rate applies after Android Auto restarts.

The playback guard verifies the rendering surface before switching to Android Auto and restores the factory map when the session ends.

## Build dependencies

- The AArch64 receiver payload uses `receiver.c`, the shared protocol code under `Tools/aacluster/diagnostics` and the layout in `receiver.ld`. The release builder combines it with the matching supplier receiver library and checks the firmware variant.
- The standalone decoder uses `omx_decode_capture.c` and `cluster_surface.c` with `WITH_CLUSTER_SURFACE=1`, `CLUSTER_QUALITY_PROFILE=1` and `WL_EGL_PLATFORM` for the packaged configuration. It requires OpenMAX IL 1.1.2 headers, the Wayland IVI application protocol, Wayland, EGL and GLES2 headers and the corresponding target libraries. Put the OpenMAX headers in an `omx-headers/` directory and include both that directory and its parent. Use the glibc ABI from the supported target firmware.
- See [Building HMI+](../../BUILD.md) for reference package and supplier file requirements.
