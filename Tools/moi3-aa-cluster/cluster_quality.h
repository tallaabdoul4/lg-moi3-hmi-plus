#ifndef CLUSTER_QUALITY_H
#define CLUSTER_QUALITY_H

#ifndef CLUSTER_QUALITY_PATH
#define CLUSTER_QUALITY_PATH "/tmp/moi3-aa-cluster/cluster-quality.active"
#endif

/* The old stock video setter negotiates 30 or 60 fps. The selected rate
 * limits local presentation and the OEM cluster encoder at fixed 720p. */
struct cluster_quality { unsigned resolution, output_fps; };

static inline struct cluster_quality cluster_quality_defaults(void)
{
    return (struct cluster_quality){720,30};
}

static inline int cluster_quality_valid(struct cluster_quality q)
{
    return q.resolution==720 &&
           (q.output_fps==10 || q.output_fps==20 || q.output_fps==30);
}

/* Canonical small profile written by the guard and HMI. No partial updates. */
static inline int cluster_quality_parse(const char *text,unsigned size,struct cluster_quality *out)
{
    if(!size || size>16)return -1;
    if(text[size-1]=='\n')size--;
    unsigned at=0,values[2]={0,0};
    for(unsigned field=0;field<2;field++){
        unsigned begin=at;
        while(at<size && text[at]>='0' && text[at]<='9'){
            values[field]=values[field]*10+(unsigned)(text[at++]-'0');
            if(values[field]>1080)return -1;
        }
        if(at==begin || (at-begin>1 && text[begin]=='0'))return -1;
        if(field==0){if(at>=size || text[at++]!=' ')return -1;}
    }
    /* Accept profiles saved by the experimental 1080p build, retaining FPS. */
    if(values[0]!=720 && values[0]!=1080)return -1;
    struct cluster_quality q={720,values[1]};
    if(at!=size || !cluster_quality_valid(q))return -1;
    *out=q;return 0;
}

struct cluster_quality_geometry {
    unsigned width,height,crop_top,crop_bottom,stock_resolution,logical_dpi,real_dpi,decoder_depth;
};

static inline struct cluster_quality_geometry cluster_quality_geometry(void)
{
    return (struct cluster_quality_geometry){1280,720,120,600,2,160,160,3};
}

static inline unsigned cluster_quality_interval_ms(unsigned fps)
{
    return (1000+fps/2)/fps;
}
#endif
