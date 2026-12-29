#ifndef CARPLAY_TILE_SURFACE_H
#define CARPLAY_TILE_SURFACE_H

#include <stddef.h>

int tile_surface_open(void);
int tile_surface_draw(const unsigned char *nv12, size_t bytes, unsigned width,
                      unsigned height, unsigned stride, unsigned slice_height);
void tile_surface_close(void);

#endif
