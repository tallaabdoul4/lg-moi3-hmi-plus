#ifndef CLUSTER_CONFIG_WIRE_H
#define CLUSTER_CONFIG_WIRE_H
#include "cluster_config.h"
#if CLUSTER_QUALITY_PROFILE
#define CLUSTER_CONFIG_WIRE_SIZE 72
#define CLUSTER_CONFIG_WIRE_VERSION 2
#else
#define CLUSTER_CONFIG_WIRE_SIZE 64
#define CLUSTER_CONFIG_WIRE_VERSION 1
#endif
/* Versioned little-endian IPC, independent of C struct layout. */
static inline void cluster_config_encode(const struct cluster_config *c,unsigned char *wire) {
    int fields[CLUSTER_CONFIG_WIRE_SIZE/4]={CLUSTER_CONFIG_WIRE_VERSION,c->hide_turn_card,c->content_safe_area,c->offset_x,c->offset_y,
        c->content_inset_top,c->content_inset_bottom,c->stall_timeout_seconds,
        c->restore_native_on_stop,c->log_level,c->frame_dump_enabled,
        c->margin_top,c->margin_bottom,c->margin_left,c->margin_right,c->preserve_aspect_ratio
#if CLUSTER_QUALITY_PROFILE
        ,(int)c->quality.resolution,(int)c->quality.output_fps
#endif
    };
    for(unsigned i=0;i<CLUSTER_CONFIG_WIRE_SIZE/4;i++)for(unsigned j=0;j<4;j++)wire[i*4+j]=(unsigned char)((unsigned)fields[i]>>(j*8));
}
static inline int cluster_config_decode(const unsigned char *wire,unsigned size,struct cluster_config *out) {
    if(size!=CLUSTER_CONFIG_WIRE_SIZE)return -1;
    int v[CLUSTER_CONFIG_WIRE_SIZE/4];
    for(unsigned i=0;i<CLUSTER_CONFIG_WIRE_SIZE/4;i++){
        unsigned value=0;for(unsigned j=0;j<4;j++)value|=(unsigned)wire[i*4+j]<<(j*8);
        v[i]=(int)value;
    }
    if(v[0]!=CLUSTER_CONFIG_WIRE_VERSION)return -1;
    struct cluster_config c={v[1],v[2],v[3],v[4],v[5],v[6],v[7],v[8],v[9],v[10],v[11],v[12],v[13],v[14],v[15]
#if CLUSTER_QUALITY_PROFILE
        ,{(unsigned)v[16],(unsigned)v[17]}
#endif
    };
    if(!cluster_config_valid(&c))return -1;
    *out=c;return 0;
}
#endif
