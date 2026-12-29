/* Independent MOI3 cluster protocol prototype; exact stock build only.
 * No executable/HMI patch, no primary callbacks reused; optional external IPC.
 */
#ifdef DIAG_TRANSLATE_NAV_EXTENSIONS
#define DIAG_NAV_SNAPSHOT
static void observe_navigation(void *router, unsigned short id, const unsigned char *wire, unsigned long size);
#include "nav_snapshot.h"
#endif
#if CLUSTER_STARTUP_FOCUS
#define DIAG_RX_WRAPPER startup_focus_rx
#endif
#define aacl_init observer_init
#include "../aacluster/diagnostics/protocol_trace.c"
#undef aacl_init
#ifndef CLUSTER_PROFILE
#define CLUSTER_PROFILE 0
#endif
#define PTR(p,o) (*(void**)((u8*)(p)+(o)))
#define U32(p,o) (*(u32*)((u8*)(p)+(o)))
#define FN(off,type) ((type)(image_base()+(off)))
#ifndef CLUSTER_LIVE
#define CLUSTER_LIVE 0
#endif
#ifndef CLUSTER_RELIABLE
#define CLUSTER_RELIABLE 0
#endif
#ifndef CLUSTER_RELIABLE_WORKER
#define CLUSTER_RELIABLE_WORKER 0
#endif
#ifdef CLUSTER_TRANSPORT_HOST
#include <pthread.h>
#endif
#include "cluster_reliable.h"
#ifndef CLUSTER_LIVE_PATH
#define CLUSTER_LIVE_PATH "/tmp/moi3-aa-cluster/live.sock"
#endif
#ifndef CLUSTER_MAP_ONLY
#define CLUSTER_MAP_ONLY 0
#endif
#ifndef CLUSTER_EXTERNAL_CONFIG
#define CLUSTER_EXTERNAL_CONFIG 0
#endif
#ifndef CLUSTER_PINCH_TEST
#define CLUSTER_PINCH_TEST 0
#endif
#ifndef CLUSTER_STARTUP_FOCUS
#define CLUSTER_STARTUP_FOCUS 0
#endif
#if CLUSTER_STARTUP_FOCUS
#include "cluster_start_focus.h"
#endif
#ifndef CLUSTER_SESSION_RECOVERY
#define CLUSTER_SESSION_RECOVERY 0
#endif
#if CLUSTER_SESSION_RECOVERY
#include "cluster_session_recovery.h"
#endif
#if CLUSTER_PINCH_TEST
#include "cluster_pinch.h"
#endif
#include "cluster_config_wire.h"
#ifndef CLUSTER_AUX_MAP
#define CLUSTER_AUX_MAP 0
#endif
struct context {
    void *router;
    struct context *previous;
    u8 video[128],input[128];
    u64 video_vtable[16],input_vtable[8],callbacks[10],handler;
    u64 configs[8];
    i64 capture_fd;
    u32 capture_bytes,frames,codecs;
    i64 live_fd;
    u32 live_sequence,live_generation,live_errors,generation;
#if CLUSTER_SESSION_END
    u32 ended_generation;
#endif
#if CLUSTER_SESSION_LIVENESS
    u64 last_phone_rx_ms;
#endif
    struct cluster_window *live_window;
    int live_failed;
    int needs_stream_restart;
    i64 transport_status_fd;
    u64 transport_status_ms;
    u64 transport_mutex[8],transport_thread;
    i64 transport_wake_fd;
    u32 transport_stop,transport_started;
    struct cluster_config config;
    int config_loaded;
#if CLUSTER_STARTUP_FOCUS
    struct cluster_start_focus startup_focus;
#endif
#if CLUSTER_SESSION_RECOVERY
    struct cluster_session_recovery recovery;
    u32 transport_session;
    u32 recovery_requested_generation;
    int transport_stream_active, transport_probe_sent;
    u64 transport_probe_due;
#endif
#ifdef DIAG_NAV_SNAPSHOT
    struct cluster_navigation navigation;
#endif
#if CLUSTER_PINCH_TEST
    struct pinch_state pinch;
#endif
};
_Static_assert(sizeof(struct context)<=4096,"context exceeds its mmap allocation");
__attribute__((section(".data"))) static struct context *ctx=0;
__attribute__((section(".data"))) static u32 generations=0;
__attribute__((section(".data"))) static u32 live_generations=0;
#if CLUSTER_QUALITY_PROFILE
__attribute__((section(".data"))) static struct cluster_quality active_quality={720,30};
__attribute__((section(".data"))) static int quality_ready=0;
#endif
static struct context *video_context(void *self){
    return (struct context*)((u8*)self-__builtin_offsetof(struct context,video));
}
static void note(const char *message) {struct line l;begin(&l,message);emit(&l);}
#if CLUSTER_QUALITY_PROFILE
/* One active profile per Android Auto process. The guard writes it before
 * launching its matched helper and never changes it during a connection. */
/* Aggregate copies in the larger v2 config must resolve inside this image. */
__attribute__((visibility("hidden"))) void *memcpy(void *dest,const void *src,__SIZE_TYPE__ count)
{
    volatile unsigned char *out=dest;
    const volatile unsigned char *in=src;
    for(__SIZE_TYPE__ i=0;i<count;i++)out[i]=in[i];
    return dest;
}

static int load_active_quality(void)
{
    static const char path[]=CLUSTER_QUALITY_PATH;
    char text[17];
    i64 fd=syscall6(56,(u64)-100,(u64)path,0xa0800,0,0,0);
    if(fd==-2)return 0; /* Default profile also applies to a missing snapshot. */
    if(fd<0)return -1;
    i64 size=syscall6(63,(u64)fd,(u64)text,sizeof(text),0,0,0);
    syscall6(57,(u64)fd,0,0,0,0,0);
    if(size<=0 || size>=(i64)sizeof(text))return -1;
    return cluster_quality_parse(text,(unsigned)size,&active_quality);
}

static unsigned quality_varint(u8 *out,unsigned value)
{
    if(value>=128){out[0]=(u8)((value&127)|128);out[1]=(u8)(value>>7);return 2;}
    *out=(u8)value;return 1;
}
#endif
#if CLUSTER_SESSION_RECOVERY
static void session_recovery_tick(struct context *c,u64 now);
static void session_transport_inactive(struct context *c);
#if CLUSTER_SESSION_END
static void session_end(struct context *c);
#endif
#endif
#if CLUSTER_STARTUP_FOCUS
static u64 startup_focus_time(void)
{
    struct {i64 sec,nsec;} time;
    if(syscall6(113,1,(u64)&time,0,0,0,0))return 0;
    return (u64)time.sec*1000+(u64)time.nsec/1000000;
}
#if CLUSTER_SESSION_LIVENESS
enum { CLUSTER_PHONE_IDLE_TIMEOUT_MS=8000 };
static void session_liveness_seen(struct context *c)
{
    if(c!=ctx)return;
    u64 now=startup_focus_time();
    if(now)__atomic_store_n(&c->last_phone_rx_ms,now,__ATOMIC_RELEASE);
}
#endif

static int startup_focus_setup(void *self,int codec_type)
{
    int result=FN(0xf6b00,int(*)(void*,int))(self,codec_type);
    struct context *c=video_context(self);
    u64 now=startup_focus_time();
#if CLUSTER_SESSION_RECOVERY
    if(!result)c->recovery.focus_allowed=1;
#endif
    if(!result && c==ctx && c->video[8] && now && cluster_start_focus_begin(&c->startup_focus,now)){
        note("CLUSTER_START_FOCUS_ARMED");
    }
    return result;
}

static void startup_focus_open(void *self,u8 channel)
{
    cluster_start_focus_open(&video_context(self)->startup_focus);
#if CLUSTER_SESSION_RECOVERY
    struct context *c=video_context(self);
    cluster_recovery_cancel(&c->recovery);
    c->recovery.playing=0;c->recovery.focus_allowed=1;
    session_transport_inactive(c);
#endif
    FN(0xf7100,void(*)(void*,u8))(self,channel);
}

static void startup_focus_close(void *self,u8 channel)
{
    cluster_start_focus_cancel(&video_context(self)->startup_focus);
#if CLUSTER_SESSION_RECOVERY
    struct context *c=video_context(self);
#if CLUSTER_SESSION_END
    session_end(c);
#endif
    cluster_recovery_cancel(&c->recovery);
    c->recovery.playing=0;c->recovery.focus_allowed=0;
    session_transport_inactive(c);
#endif
    FN(0xf7188,void(*)(void*,u8))(self,channel);
}

/* Check after stock routing completes and only on its native thread. Setup
 * already sent the initial unsolicited focus notification. A bounded retry
 * repeats that exact notification if the secondary video never arrives. */
static u64 startup_focus_rx(void *router,u8 channel,const void *shared)
{
    u64 result=rx_hook(router,channel,shared);
    struct context *c=ctx;
#if CLUSTER_SESSION_RECOVERY
    if(result || !c || c->router!=router)return result;
#if CLUSTER_SESSION_LIVENESS
    if(shared)session_liveness_seen(c);
    if(c->live_generation && __atomic_load_n(&c->ended_generation,__ATOMIC_ACQUIRE)==c->live_generation){
        cluster_start_focus_cancel(&c->startup_focus);
        cluster_recovery_cancel(&c->recovery);
        c->recovery.playing=0;c->recovery.focus_allowed=0;
        return result;
    }
#endif
    if(!c->startup_focus.remaining && c->recovery.phase==RECOVERY_IDLE){
        u32 requested=__atomic_load_n(&c->recovery_requested_generation,__ATOMIC_ACQUIRE);
        if(!c->recovery.playing || !c->recovery.focus_allowed || !requested ||
           requested==c->recovery.attempted_generation)return result;
    }
#else
    if(result || !c || c->router!=router || !c->startup_focus.remaining)return result;
#endif
    if(!c->video[8] || PTR(router,0x100+40*8)!=c->video ||
       ((const u8*)router)[c->video[9]]!=40){
        cluster_start_focus_cancel(&c->startup_focus);
#if CLUSTER_SESSION_RECOVERY
        cluster_recovery_cancel(&c->recovery);
        c->recovery.playing=0;
        session_transport_inactive(c);
#endif
        return result;
    }
    u64 now=startup_focus_time();
#if CLUSTER_SESSION_RECOVERY
    if(now)session_recovery_tick(c,now);
#endif
    if(now && cluster_start_focus_retry(&c->startup_focus,now)){
        note("CLUSTER_START_FOCUS_RETRY");
        FN(0xf69d0,void(*)(void*,int,int))(c->video,1,1);
    }
    return result;
}
#endif
#if CLUSTER_PINCH_TEST
static void pinch_log(struct context *c,const char *event){
    struct line l;begin(&l,event);str(&l," generation=");number(&l,c->generation);
    str(&l," session=");number(&l,U32(c->video,0x24));emit(&l);
}
static u64 pinch_time(void){
    struct {i64 sec,nsec;} ts;
    if(syscall6(113,1,(u64)&ts,0,0,0,0))return 0;
    return (u64)ts.sec*1000000+(u64)ts.nsec/1000;
}
static void pinch_finish(struct context *c){
    if(c->pinch.direction && c->pinch.step && c->input[8]){
        u64 now=pinch_time();if(!now)now=c->pinch.due;
        u8 packet[96];u32 size;
        if(c->pinch.step>=2 && c->pinch.step<=10){
            size=pinch_packet(packet,now,10,c->pinch.direction);
            tx_hook(c->router,c->input[9],packet,size);now++;
        }
        size=pinch_packet(packet,now,11,c->pinch.direction);
        tx_hook(c->router,c->input[9],packet,size);
        pinch_log(c,"CLUSTER_PINCH_RELEASED");
    }
    c->pinch.direction=0;
}
static void pinch_tick(struct context *c){
    if(c!=ctx || !c->input[8])return;
    u64 now=pinch_time();if(!now)return;
    if(c->pinch.direction && now>c->pinch.due+500000){pinch_finish(c);return;}
    if(!c->pinch.direction){
        if(c->frames%30!=0)return;
        i64 fd=syscall6(56,(u64)-100,(u64)PINCH_REQUEST_PATH,0xA0800,0,0,0);
        if(fd<0)return;
        u32 request[5]={0,0,0,0,0};
        i64 n=syscall6(63,(u64)fd,(u64)request,sizeof(request),0,0,0);
        syscall6(57,(u64)fd,0,0,0,0,0);
        if(syscall6(35,(u64)-100,(u64)PINCH_REQUEST_PATH,0,0,0,0))return;
        if(n!=16 || request[0]!=PINCH_MAGIC || request[1]!=c->generation ||
           request[2]!=U32(c->video,0x24) || (request[3]!=1 && request[3]!=2)){
            pinch_log(c,"CLUSTER_PINCH_REJECTED");return;
        }
        c->pinch.direction=request[3];c->pinch.step=0;c->pinch.due=now;
        pinch_log(c,"CLUSTER_PINCH_BEGIN");
    }
    if(now<c->pinch.due)return;
    u8 packet[96];u32 size=pinch_packet(packet,now,c->pinch.step,c->pinch.direction);
    tx_hook(c->router,c->input[9],packet,size);
    if(++c->pinch.step==12){c->pinch.direction=0;pinch_log(c,"CLUSTER_PINCH_SENT");}
    else c->pinch.due=now+30000;
}
#endif
#ifdef DIAG_TRANSLATE_NAV_EXTENSIONS
static void publish_navigation(const struct cluster_navigation *nav)
{
    static const char path[] = CLUSTER_NAV_INPUT;
    i64 fd = syscall6(56,(u64)-100,(u64)path,0xa0801,0,0,0);
    if (fd < 0) return;
    syscall6(68,(u64)fd,(u64)nav,sizeof(*nav),0,0,0);
    syscall6(57,(u64)fd,0,0,0,0,0);
}

static void observe_navigation(void *router, u16 id, const u8 *wire, u64 size)
{
    struct context *current = ctx;
    if (!current || current->router != router || size > 8192) return;
    struct { i64 sec, nsec; } time;
    if (syscall6(113,0,(u64)&time,0,0,0,0) || time.sec <= 0) return;
    u64 now = (u64)time.sec*1000 + (u64)time.nsec/1000000;
    if (nav_snapshot_update(&current->navigation,id,(struct nav_slice){wire,(unsigned)size},now)) {
        current->navigation.generation=(uint16_t)current->generation;
        publish_navigation(&current->navigation);
    }
}

static void translate_navigation(void *endpoint,u16 id,const u8 *wire,u64 size){
    if(size>8192 || !PTR(endpoint,0x40)){note("NAV_TRANSLATE_REJECTED");return;}
    struct nav_output out;struct nav_slice input={wire,(unsigned)size};
    int result=id==0x8006?nav_turn(input,&out):nav_distance(input,&out);
    if(result<=0){note(result<0?"NAV_TRANSLATE_REJECTED":"NAV_TRANSLATE_NO_STEP_DISTANCE");return;}
    u64 object[64];
    u64 ctor=id==0x8006?0x166d00:0x167188;
    u64 dtor=id==0x8006?0x166e70:0x167290;
    u64 handler=id==0x8006?0xfcc70:0xfcda8;
    FN(ctor,void(*)(void*))(object);
    int ok=FN(0x1ec6e8,int(*)(void*,const void*,int))(object,out.wire,(int)out.size);
    if(ok)FN(handler,void(*)(void*,const void*))(endpoint,object);
    FN(dtor,void(*)(void*))(object);
    note(ok?(id==0x8006?"NAV_TURN_TRANSLATED":"NAV_DISTANCE_TRANSLATED"):"NAV_TRANSLATE_PARSE_FAILED");
}
#endif
static void *allocate_context(void) {
    i64 p=syscall6(222,0,4096,3,0x22,(u64)-1,0);
    return p<0 && p>=-4095 ? (void*)0:(void*)p;
}
/* Typed temporary message: ParseFromArray clears its destination. Never parse
 * a fragment directly over a live message. Never call deleting destructor D0. */
static int merge_fragment(void *dst,const u8 *wire,int size,u64 ctor,u64 merge,u64 dtor) {
    u64 scratch[64];
    FN(ctor,void(*)(void*))(scratch);
    int ok=FN(0x1ec6e8,int(*)(void*,const void*,int))(scratch,wire,size);
    if(ok)FN(merge,void(*)(void*,const void*))(dst,scratch);
    FN(dtor,void(*)(void*))(scratch);
    if(!ok)note("PROTO_FRAGMENT_FAILED");
    return ok;
}
static struct cluster_config discovery_config(void) {
    struct cluster_config c=cluster_config_defaults(CLUSTER_MAP_ONLY);
#if CLUSTER_QUALITY_PROFILE
    c.quality=active_quality;
#endif
#if CLUSTER_EXTERNAL_CONFIG
    char text[1025];u64 n=0;
    i64 fd=syscall6(56,(u64)-100,(u64)CLUSTER_CONFIG_PATH,0xA0800,0,0,0);
    if(fd<0)return c;
    while(n<sizeof(text)-1){
        i64 got=syscall6(63,(u64)fd,(u64)(text+n),sizeof(text)-1-n,0,0,0);
        if(got<0){n=sizeof(text)-1;break;}
        if(!got)break;
        n+=(u64)got;
    }
    syscall6(57,(u64)fd,0,0,0,0,0);
    text[n]=0;
    int valid=n<sizeof(text)-1;
    for(u64 i=0;i<n;i++)if(!text[i])valid=0;
    if(!valid || cluster_config_parse(text,&c)){
        note("CLUSTER_CONFIG_REJECTED");
#if CLUSTER_QUALITY_PROFILE
        c=cluster_config_defaults(CLUSTER_MAP_ONLY);c.quality=active_quality;return c;
#else
        return cluster_config_defaults(CLUSTER_MAP_ONLY);
#endif
    }
    if(c.log_level>=1)note("CLUSTER_CONFIG_APPLIED");
#endif
    return c;
}
static void tag_service(void *response,u32 id,int cluster,const struct cluster_config *snapshot) {
    u32 count=U32(response,0x28);void *rep=PTR(response,0x30);
    if(!rep || count>255)return;
    for(u32 i=0;i<count;i++){
        void *s=PTR(rep,8+(u64)i*8);
        if(!s || U32(s,0x88)!=id)continue;
        u32 bits=U32(s,0x18);
        if(bits&4){
            /* AUXILIARY navigation is an isolated content-provider experiment,
             * not a different physical display. Logical ID stays1. */
            const u8 video[]={0x30,(u8)cluster,0x38,(u8)(cluster && CLUSTER_AUX_MAP?2:cluster),
                              0x40,0x82,0x80,0x04};
            int video_size=cluster && CLUSTER_AUX_MAP?(int)sizeof(video):4;
            merge_fragment(PTR(s,0x28),video,video_size,0x12c3c8,0x18c8d0,0x12c508);
            if((CLUSTER_MAP_ONLY || CLUSTER_EXTERNAL_CONFIG) && cluster){
                struct cluster_config options=*snapshot;
                void *media=PTR(s,0x28),*configs=PTR(media,0x48);
                u32 n=U32(media,0x40);
                if(configs && n<=8)for(u32 j=0;j<n;j++){
                    /* VideoConfiguration.ui_config.hidden_ui_elements += 5:
                     * HU supplies turn data, so phone hides its cluster card.
                     * Phone-side interpretation is gated on HU request >=4.3. */
                    /* Supplying UiConfig replaces the phone's legacy margin
                     * fallback. Preserve the coded frame's120+120 borders
                     * explicitly, or the car marker falls below our crop. */
                    /* Camera/content safe area (field2) is separate from the
                     * encoded black borders (field1), both in full-frame rows. */
#if CLUSTER_QUALITY_PROFILE
                    struct cluster_quality_geometry geometry=cluster_quality_geometry();
                    u8 ui[24]={0x5a,0,0x0a,0};
                    u32 size=4;
                    ui[size++]=0x08;size+=quality_varint(ui+size,geometry.crop_top);
                    ui[size++]=0x10;size+=quality_varint(ui+size,geometry.height-geometry.crop_bottom);
                    ui[3]=(u8)(size-4);
#else
                    u8 ui[24]={0x5a,0,0x0a,0x04,0x08,0x78,0x10,0x78};
                    u32 size=8;
#endif
                    if(options.content_safe_area){
                        ui[size++]=0x12;u32 length_index=size++;
                        ui[size++]=0x08;
                        u32 v=(u32)options.content_inset_top;
                        if(v>=128)ui[size++]=(u8)((v&127)|128);
                        ui[size++]=(u8)(v>=128?v>>7:v);
                        ui[size++]=0x10;v=(u32)options.content_inset_bottom;
                        if(v>=128)ui[size++]=(u8)((v&127)|128);
                        ui[size++]=(u8)(v>=128?v>>7:v);
                        ui[length_index]=(u8)(size-length_index-1);
                    }
                    if(options.hide_turn_card){ui[size++]=0x28;ui[size++]=5;}
                    ui[1]=(u8)(size-2);
                    merge_fragment(PTR(configs,8+(u64)j*8),ui,(int)size,0x12c940,0x169e18,0x12cb00);
                }
            }
        }
        if(bits&8){
            const u8 input[]={0x28,(u8)cluster};
            merge_fragment(PTR(s,0x30),input,sizeof(input),0x12e9f8,0x18ce90,0x12eb88);
        }
    }
}
static u64 noop(void *self) {(void)self;return 0;}
static void video_discovery(void *self,void *response){
    struct context *c=video_context(self);
    if(c->config_loaded!=1){c->config=discovery_config();c->config_loaded=1;}
    FN(0xf6390,void(*)(void*,void*))(self,response);
    tag_service(response,40,1,&c->config);
}
static void input_discovery(void *self,void *response){
    (void)self;
    /* service 41, input keycodes [23,65536], display_id 1 */
#if CLUSTER_PINCH_TEST
    /* Touchscreen belongs only to logical cluster display1, full coded frame. */
    static const u8 entry[]={0x0a,0x16,0x08,0x29,0x22,0x12,0x0a,0x04,0x17,0x80,0x80,0x04,
                           0x12,0x08,0x08,0x80,0x0a,0x10,0xd0,0x05,0x18,0x02,0x28,0x01};
#else
    static const u8 entry[]={0x0a,0x0c,0x08,0x29,0x22,0x08,0x0a,0x04,0x17,0x80,0x80,0x04,0x28,0x01};
#endif
    merge_fragment(response,entry,sizeof(entry),0x12a838,0x18e4e0,0x12ab38);
}
static int input_route(void *self,u8 channel,u16 type,const void *shared){
    if(type!=0x8002)return -253;
    if(!((u8*)self)[8] || ((u8*)self)[9]!=channel)return -253;
    if(!shared)return -8;
    const u8 *io=*(const u8 *const*)((const u8*)shared+8);
    if(!io)return -8;
    u64 offset=*(const u64*)(io+0x10),limit=*(const u64*)(io+0x18);
    const u8 *base=*(const u8 *const*)io;
    if(!base || offset>limit || limit-offset<2 || limit-offset>4096)return -8;
    u64 request[64];FN(0x14b768,void(*)(void*))(request);
    int ok=FN(0x1ec6e8,int(*)(void*,const void*,int))(request,base+offset+2,(int)(limit-offset-2));
    int status=0;
    if(ok){
        u32 count=U32(request,0x20);void *rep=PTR(request,0x28);
        if(count>64 || (count && !rep))status=-18;
        else for(u32 i=0;i<count;i++){
            u32 key=U32(rep,8+(u64)i*4);
            if(key!=23 && key!=65536)status=-18;
        }
    }
    FN(0x14b8a8,void(*)(void*))(request);
    if(!ok)return -8;
    u8 reply[13]={0x80,0x03,0x08};u32 size=3;u64 value=(u64)(i64)status;
    do{u8 b=(u8)(value&127);value>>=7;reply[size++]=(u8)(b|(value?128:0));}while(value);
    tx_hook(PTR(self,0x10),channel,reply,size);
    note(status?"CLUSTER_INPUT_KEYS_REJECTED":"CLUSTER_INPUT_BOUND");return 0;
}
/* Atomic nonblocking datagrams keep decoder/render progress off the receiver
 * thread. Sequence numbers let the helper fail visibly on any lost packet,
 * rather than silently decode a corrupt prediction chain. */
struct live_iovec {const void *base;u64 len;};
struct live_msghdr {const void *name;u32 namelen,pad;void *iov;u64 iovlen;void *control;u64 controllen;u32 flags,pad2;};
static void live_status(struct context *c,int force){
    struct cluster_window *w=c->live_window;if(!w)return;
    struct {i64 sec,nsec;} ts={0};syscall6(113,1,(u64)&ts,0,0,0,0);
    u64 now=(u64)ts.sec*1000+(u64)ts.nsec/1000000;
    if(!force&&now-c->transport_status_ms<2000)return;
    c->transport_status_ms=now;
    if(c->transport_status_fd<0){static const char path[]="/tmp/moi3-aa-cluster/transport.status";c->transport_status_fd=syscall6(56,(u64)-100,(u64)path,0xa0801,0,0,0);}
    if(c->transport_status_fd<0)return;
    struct line l;begin(&l,"TRANSPORT");
#define STATUS(key,value) do {str(&l," " key "=");number(&l,(value));}while(0)
    STATUS("generation",c->live_generation);STATUS("pending",w->count);STATUS("bytes",w->used);STATUS("cursor",w->cursor);
    STATUS("head",w->count?cluster_window_at(w,0)->header.sequence:0);STATUS("sent",w->highest_sent);
    STATUS("ack_seen",w->ack_seen);STATUS("ack_good",w->ack_good);STATUS("bad_peer",w->ack_bad_peer);STATUS("bad_ack",w->ack_bad_value);
    STATUS("recv_errno",w->recv_errno);STATUS("send_errno",w->send_errno);STATUS("send_errors",w->send_errors);
    STATUS("failed",c->live_failed);STATUS("stopping",__atomic_load_n(&c->transport_stop,__ATOMIC_ACQUIRE));
    STATUS("needs_stream",c->needs_stream_restart);
#undef STATUS
    while(l.n<sizeof(l.b)-1)l.b[l.n++]=' ';l.b[l.n++]='\n';syscall6(68,(u64)c->transport_status_fd,(u64)l.b,l.n,0,0,0);
}
#if CLUSTER_SESSION_RECOVERY
static void session_request_recovery(struct context *c)
{
    c->needs_stream_restart=1;
    __atomic_store_n(&c->recovery_requested_generation,c->live_generation,__ATOMIC_RELEASE);
}

static int session_acknowledged_prefix(struct context *c)
{
    struct cluster_window *w=c->live_window;
    return w && (w->count ? cluster_window_at(w,0)->header.sequence>2 :
                 w->has_sent && w->highest_sent>=2);
}

/* Replay the already acknowledged Start record, with its original identity.
 * An intact consumer ignores the duplicate. A replacement consumer cannot
 * start from sequence one and asks for the missing prefix using retry=1. */
static void session_probe(struct context *c,u64 now,const void *address,u32 address_size)
{
    struct cluster_window *w=c->live_window;
    if(c->live_failed || !c->transport_stream_active || w->count ||
       !w->has_sent || w->highest_sent<2 || now<c->transport_probe_due)return;
    struct cluster_live_header start={CLUSTER_RELIABLE_MAGIC,2,0,c->live_generation,c->transport_session,1,0};
    i64 sent=syscall6(206,(u64)c->live_fd,(u64)&start,sizeof(start),0x4040,(u64)address,address_size);
    if(sent==sizeof(start))c->transport_probe_sent=1;
    c->transport_probe_due=now+1000;
}
#endif
#if CLUSTER_SESSION_END
/* Only private IPC state is touched. Caller holds the transport mutex. */
static void queue_session_end_locked(struct context *c,const char *event)
{
    c->transport_stream_active=0;c->transport_probe_sent=0;
    if(c->live_generation && __atomic_load_n(&c->ended_generation,__ATOMIC_ACQUIRE)!=c->live_generation){
        __atomic_store_n(&c->ended_generation,c->live_generation,__ATOMIC_RELEASE);
        __atomic_store_n(&c->recovery_requested_generation,0,__ATOMIC_RELEASE);
        if(c->live_window && c->live_fd>=0){
            struct cluster_live_header end={CLUSTER_RELIABLE_MAGIC,5,0,c->live_generation,c->transport_session,c->live_sequence++,0};
            cluster_window_reset(c->live_window);
            cluster_window_put(c->live_window,&end,0);
            c->live_failed=1;
            note(event);
        }
    }
}
#endif
__attribute__((noinline)) static void live_pump(struct context *c){
    struct cluster_window *w=c->live_window;if(!w)return;
    static const struct {u16 family;char path[108];} address={1,CLUSTER_LIVE_PATH};
    unsigned acknowledged=0;
    for(unsigned i=0;i<16;i++){
        struct cluster_ack ack={0};struct {u16 family;char path[108];} peer={0};
        struct live_iovec v={&ack,sizeof(ack)};
        struct live_msghdr m={&peer,sizeof(peer),0,&v,1,0,0,0,0};
        i64 n=syscall6(212,(u64)c->live_fd,(u64)&m,0x40,0,0,0);if(n<0){w->recv_errno=(unsigned)-n;break;}
        w->ack_seen++;
        int same=m.namelen==2+sizeof(CLUSTER_LIVE_PATH);
        for(unsigned j=0;j<sizeof(CLUSTER_LIVE_PATH)&&same;j++)if(peer.path[j]!=address.path[j])same=0;
        if(n==sizeof(ack)&&!(m.flags&0x20)&&same){
#if CLUSTER_SESSION_RECOVERY
            if(!w->count && c->transport_probe_sent && c->transport_stream_active && !c->live_failed &&
               ack.magic==CLUSTER_ACK_MAGIC && ack.generation==c->live_generation && ack.session==c->transport_session){
                if(ack.retry==1 && ack.next==0){
                    struct cluster_live_header abort={CLUSTER_RELIABLE_MAGIC,5,0,c->live_generation,c->transport_session,w->highest_sent,0};
                    c->live_failed=1;session_request_recovery(c);c->transport_probe_sent=0;
                    cluster_window_reset(w);cluster_window_put(w,&abort,0);
                    note("CLUSTER_RELIABLE_IDLE_CONSUMER_REPLACED");live_status(c,1);break;
                }
                if(ack.retry==0 && ack.next==w->highest_sent+1){
                    c->transport_probe_sent=0;w->ack_good++;continue;
                }
            }
#endif
            if(ack.magic==CLUSTER_ACK_MAGIC&&ack.retry==1&&ack.next==0&&w->count){
                struct cluster_live_header first=cluster_window_at(w,0)->header;
                if(first.sequence&&first.generation==ack.generation&&first.session==ack.session){
                    /* A brand-new decoder has lost the ACKed prediction history.
                     * Do not fill RAM retrying a prefix that is no longer held. */
                    c->live_failed=1;
#if CLUSTER_SESSION_RECOVERY
                    session_request_recovery(c);
#else
                    c->needs_stream_restart=1;
#endif
                    cluster_window_reset(w);
                    first.kind=5;first.size=0;cluster_window_put(w,&first,0);
                    note("CLUSTER_RELIABLE_NEEDS_NEW_STREAM");live_status(c,1);break;
                }
            }
            unsigned before=w->count;if(cluster_window_ack(w,&ack))w->ack_bad_value++;else {w->ack_good++;acknowledged+=before-w->count;}
        }
        else w->ack_bad_peer++;
    }
    struct {i64 sec,nsec;} ts={0};syscall6(113,1,(u64)&ts,0,0,0,0);
    u64 now=(u64)ts.sec*1000+(u64)ts.nsec/1000000;
#if CLUSTER_SESSION_LIVENESS
    u64 last_rx=__atomic_load_n(&c->last_phone_rx_ms,__ATOMIC_ACQUIRE);
    if(c->transport_stream_active && last_rx && now>=last_rx && now-last_rx>=CLUSTER_PHONE_IDLE_TIMEOUT_MS){
        queue_session_end_locked(c,"CLUSTER_SESSION_RX_TIMEOUT");
    }
#endif
    if(acknowledged)w->last_retry_ms=now;
#if CLUSTER_SESSION_RECOVERY
    if(acknowledged || w->count)c->transport_probe_due=now+1000;
    session_probe(c,now,&address,2+sizeof(CLUSTER_LIVE_PATH));
#endif
    int retry=w->count&&w->cursor&&now-w->last_retry_ms>=200;
    if(retry)w->last_retry_ms=now;
    for(unsigned i=0;i<4&&((retry&&i==0)||(w->cursor<w->count&&w->cursor<CLUSTER_INFLIGHT_RECORDS));i++){
        struct cluster_window_record *r=cluster_window_at(w,retry?0:w->cursor);
        unsigned n=r->header.size,first=CLUSTER_WINDOW_BYTES-r->position;if(first>n)first=n;
        struct live_iovec v[3]={{&r->header,sizeof(r->header)},{w->bytes+r->position,first},{w->bytes,n-first}};
        struct live_msghdr m={&address,2+sizeof(CLUSTER_LIVE_PATH),0,v,3,0,0,0,0};
        i64 sent=syscall6(211,(u64)c->live_fd,(u64)&m,0x4040,0,0,0);
        if(sent!=(i64)(sizeof(r->header)+n)){
            w->send_errno=(unsigned)(sent<0?-sent:0);w->send_errors++;
            if(++c->live_errors==1||c->live_errors%120==0){struct line l;begin(&l,"CLUSTER_RELIABLE_RETRY errno=");number(&l,(u64)(sent<0?-sent:0));emit(&l);}break;
        }
        if(!w->has_sent||r->header.sequence>w->highest_sent)w->highest_sent=r->header.sequence;
        w->has_sent=1;if(!retry)w->cursor++;
        if(r->header.kind==5){w->count=w->cursor=w->used=0;return;}
        if(retry)break; /* Lost cumulative ACK: one head probe, never a replay flood. */
    }
}
static int transport_mutex_init(struct context *c){
#ifdef CLUSTER_TRANSPORT_HOST
    return pthread_mutex_init((pthread_mutex_t*)c->transport_mutex,0);
#else
    return FN(0xda140,int(*)(void*,const void*))(c->transport_mutex,0);
#endif
}
static void transport_lock(struct context *c){
#ifdef CLUSTER_TRANSPORT_HOST
    pthread_mutex_lock((pthread_mutex_t*)c->transport_mutex);
#else
    FN(0xd8430,int(*)(void*))(c->transport_mutex);
#endif
}
static void transport_unlock(struct context *c){
#ifdef CLUSTER_TRANSPORT_HOST
    pthread_mutex_unlock((pthread_mutex_t*)c->transport_mutex);
#else
    FN(0xd9b40,int(*)(void*))(c->transport_mutex);
#endif
}
#if CLUSTER_SESSION_RECOVERY
static void session_transport_inactive(struct context *c)
{
    transport_lock(c);
    c->transport_stream_active=0;c->transport_probe_sent=0;
    transport_unlock(c);
}

/* GAL calls stay on the receiver thread. The private IPC worker supplies
 * only the failure indication and never accesses the native endpoint. */
static void session_recovery_tick(struct context *c,u64 now)
{
    struct cluster_session_recovery *s=&c->recovery;
    if(s->phase!=RECOVERY_IDLE && now>=s->expires_ms){
        /* Our own focus-off must be balanced even if native traffic was quiet
         * until after the recovery deadline. Explicit defocus/close cancels it. */
        if(s->phase==RECOVERY_RESUME && s->focus_allowed)
            FN(0xf69d0,void(*)(void*,int,int))(c->video,1,1);
        cluster_recovery_cancel(s);note("CLUSTER_SESSION_RECOVERY_TIMEOUT");return;
    }
    if(s->phase==RECOVERY_RESUME){
        if(now>=s->resume_ms){
            s->phase=RECOVERY_PREFIX;
            FN(0xf69d0,void(*)(void*,int,int))(c->video,1,1);
            note("CLUSTER_SESSION_RECOVERY_FOCUS_ON");
        }
        return;
    }
    if(s->phase!=RECOVERY_IDLE || !s->playing || !s->focus_allowed)return;
    u32 failed_generation=__atomic_load_n(&c->recovery_requested_generation,__ATOMIC_ACQUIRE);
    if(cluster_recovery_begin(s,failed_generation,now)){
        cluster_start_focus_cancel(&c->startup_focus);
        FN(0xf69d0,void(*)(void*,int,int))(c->video,2,1);
        note("CLUSTER_SESSION_RECOVERY_FOCUS_OFF");
    }
}
#endif
static void transport_wake(struct context *c){
    u64 one=1;if(c->transport_wake_fd>=0)syscall6(64,(u64)c->transport_wake_fd,(u64)&one,8,0,0,0);
}
#if CLUSTER_SESSION_END
/* A native router or secondary endpoint can shut down without a media Stop.
 * The old decoder otherwise treats its last picture as a healthy idle stream.
 * Retire only the current projection generation, bypassing any queued AUs. */
static void session_end(struct context *c)
{
    if(!c || c!=ctx)return;
    cluster_start_focus_cancel(&c->startup_focus);
    cluster_recovery_cancel(&c->recovery);
    c->recovery.playing=0;c->recovery.focus_allowed=0;
    transport_lock(c);
    queue_session_end_locked(c,"CLUSTER_SESSION_END");
    transport_wake(c);
    transport_unlock(c);
}

static void router_shutdown(void *router)
{
    struct context *c=ctx;
    if(c && c->router==router)session_end(c);
    FN(0x104ac8,void(*)(void*))(router);
}
#if CLUSTER_SESSION_LIVENESS
static void receiver_prepare_shutdown(void *receiver)
{
    struct context *c=ctx;
    if(c && c->router==receiver)session_end(c);
    FN(0x103328,void(*)(void*))(receiver);
}
#endif
#endif
/* Only private IPC/mmap state is touched here. No GAL calls or router pointers
 * are used by this thread; it cannot outlive or ACK a deleted native router. */
static void *transport_worker(void *argument){
    struct context *c=argument;int broken=0;
    for(;;){
        transport_lock(c);
        if(__atomic_load_n(&c->transport_stop,__ATOMIC_ACQUIRE)||c->generation<__atomic_load_n(&generations,__ATOMIC_ACQUIRE)){
            transport_unlock(c);break;
        }
        live_pump(c);live_status(c,0);
        int pending=c->live_window&&c->live_window->count;
#if CLUSTER_SESSION_RECOVERY
        int probe=c->transport_stream_active&&!c->live_failed;
#endif
        struct {int fd;short events,revents;} fds[2]={{(int)c->live_fd,1,0},{(int)c->transport_wake_fd,1,0}};
        transport_unlock(c);
        struct {i64 sec,nsec;} timeout={0,200000000};
#if CLUSTER_SESSION_RECOVERY
        if(!pending && probe){timeout.sec=1;timeout.nsec=0;}
        i64 rc=syscall6(73,(u64)fds,2,(pending||probe)?(u64)&timeout:0,0,8,0);
#else
        i64 rc=syscall6(73,(u64)fds,2,pending?(u64)&timeout:0,0,8,0);
#endif
        if((rc<0&&rc!=-4)||(fds[0].revents&56)||(fds[1].revents&56)){
            broken=(int)(rc<0?-rc:5);note("CLUSTER_RELIABLE_POLL_FAILED");break;
        }
        if(fds[1].revents&1){u64 value;syscall6(63,(u64)c->transport_wake_fd,(u64)&value,8,0,0,0);}
    }
    transport_lock(c);
    if(broken){
        c->live_failed=1;__atomic_store_n(&c->transport_stop,1,__ATOMIC_RELEASE);
#if CLUSTER_SESSION_RECOVERY
        /* An unavailable helper cannot be fixed by repeatedly cycling the
         * phone. Require evidence that a decoding prefix was acknowledged. */
        if(session_acknowledged_prefix(c))session_request_recovery(c);
#endif
        if(c->live_window)c->live_window->recv_errno=(unsigned)broken;
        live_status(c,1);
        static const struct {u16 family;char path[108];} address={1,CLUSTER_LIVE_PATH};
        struct cluster_live_header abort={CLUSTER_RELIABLE_MAGIC,5,0,c->live_generation,0,0,0};
        syscall6(206,(u64)c->live_fd,(u64)&abort,sizeof(abort),0x4040,(u64)&address,2+sizeof(CLUSTER_LIVE_PATH));
    }
    if(c->live_fd>=0){syscall6(57,(u64)c->live_fd,0,0,0,0,0);c->live_fd=-1;}
    if(c->transport_wake_fd>=0){syscall6(57,(u64)c->transport_wake_fd,0,0,0,0,0);c->transport_wake_fd=-1;}
    transport_unlock(c);return 0;
}
static int transport_start(struct context *c){
    c->transport_wake_fd=syscall6(19,0,0x80800,0,0,0,0);
    if(c->transport_wake_fd<0)return -1;
#ifdef CLUSTER_TRANSPORT_HOST
    int rc=pthread_create((pthread_t*)&c->transport_thread,0,transport_worker,c);
#else
    int rc=FN(0xdca80,int(*)(u64*,const void*,void*(*)(void*),void*))(&c->transport_thread,0,transport_worker,c);
#endif
    if(rc){syscall6(57,(u64)c->transport_wake_fd,0,0,0,0,0);c->transport_wake_fd=-1;return -1;}
    c->transport_started=1;return 0;
}
static void transport_join(struct context *c){
    transport_lock(c);
    if(!c->transport_started){transport_unlock(c);return;}
    __atomic_store_n(&c->transport_stop,1,__ATOMIC_RELEASE);transport_wake(c);
    transport_unlock(c);
#ifdef CLUSTER_TRANSPORT_HOST
    pthread_join((pthread_t)c->transport_thread,0);
#else
    FN(0xd7fe0,int(*)(u64,void**))(c->transport_thread,0);
#endif
    transport_lock(c);c->transport_started=0;transport_unlock(c);
}
static void live_packet_locked(struct context *c,u32 kind,const void *data,u64 size,u64 timestamp){
    if(!c->live_generation)return;
    if(c->live_failed){
        if(CLUSTER_RELIABLE&&!CLUSTER_RELIABLE_WORKER)live_pump(c);
        return;
    }
    struct cluster_live_header header={CLUSTER_RELIABLE?CLUSTER_RELIABLE_MAGIC:0x314c434d,kind,(u32)size,c->live_generation,U32(c->video,0x24),c->live_sequence++,timestamp};
    if(c->live_fd<0){
        c->live_fd=syscall6(198,1,0x80802,0,0,0,0); /* AF_UNIX, DGRAM|NONBLOCK|CLOEXEC */
        if(c->live_fd<0){c->live_failed=1;return;}
        /* Unix datagrams also charge queued frames to the sender. Match the
         * helper request; deployment must allow wmem_max >= 4 MiB. */
        int bytes=4*1024*1024;syscall6(208,(u64)c->live_fd,1,7,(u64)&bytes,4,0);
        if(CLUSTER_RELIABLE){
            struct {u16 family;u8 path[24];} address={1,{0}};
            const char name[]="moi3-cluster";for(unsigned i=0;i<sizeof(name)-1;i++)address.path[i+1]=(u8)name[i];
            u32 pid=(u32)syscall6(172,0,0,0,0,0,0);for(unsigned i=0;i<4;i++){address.path[16+i]=(u8)(pid>>(i*8));address.path[20+i]=(u8)(c->generation>>(i*8));}
            if(syscall6(200,(u64)c->live_fd,(u64)&address,sizeof(address),0,0,0)){
                note("CLUSTER_RELIABLE_BIND_FAILED");c->live_failed=1;
            }else if(!c->live_window){
                i64 p=syscall6(222,0,sizeof(struct cluster_window),3,0x22,(u64)-1,0);
                if(p<0&&p>=-4095){note("CLUSTER_RELIABLE_ALLOC_FAILED");c->live_failed=1;}
                else c->live_window=(struct cluster_window*)p;
            }
            if(c->live_failed){syscall6(57,(u64)c->live_fd,0,0,0,0,0);c->live_fd=-1;return;}
        }
    }
    if(CLUSTER_RELIABLE){
        if(!CLUSTER_RELIABLE_WORKER){live_pump(c);live_status(c,0);}if(c->live_failed)return;
        if(cluster_window_put(c->live_window,(const struct cluster_live_header*)&header,data)){
            note("CLUSTER_RELIABLE_WINDOW_EXHAUSTED reconnect required");c->live_failed=1;
#if CLUSTER_SESSION_RECOVERY
            if(session_acknowledged_prefix(c))session_request_recovery(c);
#endif
            live_status(c,1);
            /* Explicitly close the local decoder; never silently skip an AU. */
            struct cluster_window *w=c->live_window;cluster_window_reset(w);
            header.kind=5;header.size=0;cluster_window_put(w,(const struct cluster_live_header*)&header,0);if(!CLUSTER_RELIABLE_WORKER)live_pump(c);return;
        }
        if(!CLUSTER_RELIABLE_WORKER)live_pump(c);return;
    }
    static const struct {u16 family;char path[108];} address={1,CLUSTER_LIVE_PATH};
    struct live_iovec vec[2]={{&header,sizeof(header)},{data,size}};
    struct live_msghdr message={&address,2+sizeof(CLUSTER_LIVE_PATH),0,vec,2,0,0,0,0};
    i64 sent=syscall6(211,(u64)c->live_fd,(u64)&message,0x4040,0,0,0);
    if(sent!=(i64)(sizeof(header)+size)){
        if(++c->live_errors==1 || c->live_errors%120==0)note("CLUSTER_LIVE_SEND_FAILED");
    }
}
static void live_packet(struct context *c,u32 kind,const void *data,u64 size,u64 timestamp){
    if(!CLUSTER_LIVE||!c||size>1048576||c->generation<__atomic_load_n(&generations,__ATOMIC_ACQUIRE))return;
    if(!CLUSTER_RELIABLE_WORKER){live_packet_locked(c,kind,data,size,timestamp);return;}
    transport_lock(c);
    if(__atomic_load_n(&c->transport_stop,__ATOMIC_ACQUIRE)||c->generation<__atomic_load_n(&generations,__ATOMIC_ACQUIRE)){
        transport_unlock(c);return;
    }
    live_packet_locked(c,kind,data,size,timestamp);
    if(!c->transport_started&&!c->live_failed&&c->live_window&&transport_start(c)){
        c->live_failed=1;note("CLUSTER_RELIABLE_WORKER_FAILED");
    }
    transport_wake(c);transport_unlock(c);
}
static void live_begin(struct context *c){
    if(!CLUSTER_LIVE||c->generation<__atomic_load_n(&generations,__ATOMIC_ACQUIRE))return;
    if(CLUSTER_RELIABLE_WORKER){
        transport_lock(c);
        if(__atomic_load_n(&c->transport_stop,__ATOMIC_ACQUIRE)){
            transport_unlock(c);transport_join(c);transport_lock(c);
        }
        if(c->generation<__atomic_load_n(&generations,__ATOMIC_ACQUIRE)){
            transport_unlock(c);return;
        }
        __atomic_store_n(&c->transport_stop,0,__ATOMIC_RELEASE);
    }
    /* A real media Start supplies a new decoder prefix even when the router
     * was reused. ACKs and queued frames from the old stream cannot cross it. */
    if(c->live_window)cluster_window_reset(c->live_window);
    c->live_generation=__atomic_add_fetch(&live_generations,1,__ATOMIC_RELAXED);
    c->live_sequence=0;c->live_failed=0;c->needs_stream_restart=0;
#if CLUSTER_SESSION_LIVENESS
    session_liveness_seen(c);
#endif
#if CLUSTER_SESSION_RECOVERY
    c->transport_session=U32(c->video,0x24);
    c->transport_stream_active=1;c->transport_probe_sent=0;c->transport_probe_due=0;
    __atomic_store_n(&c->recovery_requested_generation,0,__ATOMIC_RELEASE);
#endif
    if(CLUSTER_RELIABLE_WORKER)transport_unlock(c);
}
#if CLUSTER_SESSION_RECOVERY
static int session_recovery_frame(struct context *c,const u8 *data,unsigned size)
{
    struct cluster_session_recovery *s=&c->recovery;
    if(s->phase!=RECOVERY_PREFIX || !s->playing || !s->focus_allowed || c!=ctx)return 0;
    u64 now=startup_focus_time();
    if(!now || now>=s->expires_ms || !cluster_recovery_scan(s,data,size))return 0;
    /* No reference-frame history is available in the replacement decoder.
     * Restart local IPC only when fresh parameter sets and an IDR coexist. */
    live_begin(c);
    u8 wire[CLUSTER_CONFIG_WIRE_SIZE];cluster_config_encode(&c->config,wire);
    live_packet(c,4,wire,sizeof(wire),0);
    live_packet(c,2,0,0,0);
    live_packet(c,1,s->codec,s->codec_size,0);
    cluster_recovery_cancel(s);
    note("CLUSTER_SESSION_RECOVERY_PREFIX");
    return 1;
}
#endif
static void capture(struct context *c,u32 kind,const void *data,u64 size,u64 timestamp){
    live_packet(c,kind,data,size,timestamp);
    if(!c || c->capture_fd<0)return;
    if(size>1048576 || c->capture_bytes+24+size>4194304)return;
    struct record {u32 kind,size,session,reserved;u64 timestamp;} record={kind,(u32)size,U32(c->video,0x24),0,timestamp};
    struct iovec {const void *base;u64 len;} vec[2]={{&record,24},{data,size}};
    i64 n=syscall6(66,(u64)c->capture_fd,(u64)vec,2,0,0,0);
    if(n!=(i64)(24+size)){note("CLUSTER_CAPTURE_WRITE_FAILED");syscall6(57,(u64)c->capture_fd,0,0,0,0,0);c->capture_fd=-1;}
    else c->capture_bytes+=(u32)n;
}
static int codec(void *self,void *data,u64 size){
    struct context *c=video_context(self);
    if(size>1048576 || (!data && size))return -8;
#if CLUSTER_SESSION_LIVENESS
    if(size)session_liveness_seen(c);
#endif
#if CLUSTER_SESSION_RECOVERY
    if(c->recovery.phase==RECOVERY_PREFIX && c->recovery.playing)
        cluster_recovery_scan(&c->recovery,data,(unsigned)size);
#endif
    c->codecs++;capture(c,1,data,size,0);note("CLUSTER_CODEC");return 0;
}
static int frame(void *self,u64 timestamp,const void *shared,u64 header){
    if(!shared)return -8;
    const u8 *io=*(const u8 *const*)((const u8*)shared+8);
    if(!io)return -8;
    u64 offset=*(const u64*)(io+0x10),limit=*(const u64*)(io+0x18);
    const u8 *base=*(const u8 *const*)io;
    if(!base || offset>limit || header>limit-offset || limit-offset-header>1048576)return -8;
    struct context *c=video_context(self);
#if CLUSTER_SESSION_LIVENESS
    if(limit-offset>header)session_liveness_seen(c);
#endif
#if CLUSTER_SESSION_RECOVERY
    if(c->recovery.phase!=RECOVERY_IDLE)session_recovery_frame(c,base+offset+header,(unsigned)(limit-offset-header));
#endif
#if CLUSTER_STARTUP_FOCUS
    if(limit-offset>header && c->startup_focus.remaining){
        cluster_start_focus_cancel(&c->startup_focus);
        note("CLUSTER_START_FOCUS_VIDEO");
    }
#endif
    capture(c,0,base+offset+header,limit-offset-header,timestamp);
    c->frames++;
    /* Consume-and-drop after bounded capture fills: keep the protocol independent
     * of decoder progress. This is a diagnostic sink, not a displayed frame. */
    FN(0xfa6f0,void(*)(void*,int,int))(self,(int)U32(self,0x24),1);
#if CLUSTER_PINCH_TEST
    pinch_tick(c);
#endif
    if(c->frames==1 || c->frames%120==0)note("CLUSTER_FRAME_CONSUMED");
    return 0;
}
static int focus(void *self,const void *request){
    /* Preserve requested mode; stock validates the enum. */
#if CLUSTER_STARTUP_FOCUS
    if(U32(request,0x28)==2)cluster_start_focus_cancel(&video_context(self)->startup_focus);
#endif
#if CLUSTER_SESSION_RECOVERY
    struct context *c=video_context(self);
    struct cluster_session_recovery *s=&c->recovery;
    if(U32(request,0x28)==2){s->focus_allowed=0;cluster_recovery_cancel(s);session_transport_inactive(c);}
    if(U32(request,0x28)==1){
        s->focus_allowed=1;
        transport_lock(c);
        if(s->playing && !c->live_failed)c->transport_stream_active=1;
        transport_unlock(c);
    }
#endif
    FN(0xf69d0,void(*)(void*,int,int))(self,(int)U32(request,0x28),0);
    return 1;
}
static int configuration(void *self,int index){(void)self;return index==0?0:-8;}
static int start(void *self,int session){
    (void)session;struct context *c=video_context(self);
    if(!c->config_loaded){c->config=discovery_config();c->config_loaded=1;}
    c->config_loaded=1; /* Stop/Start alone must retain the advertised snapshot. */
#if CLUSTER_SESSION_RECOVERY
    c->recovery.playing=1;
    if(c->recovery.phase!=RECOVERY_IDLE){
        cluster_recovery_clear_codec(&c->recovery);
        note("CLUSTER_SESSION_RECOVERY_NATIVE_START");
        return 0;
    }
#endif
    live_begin(c);
    if(CLUSTER_EXTERNAL_CONFIG){
        u8 wire[CLUSTER_CONFIG_WIRE_SIZE];cluster_config_encode(&c->config,wire);
        live_packet(c,4,wire,sizeof(wire),0);
    }
    capture(c,2,0,0,0);note("CLUSTER_PLAYBACK_START");
#if CLUSTER_PINCH_TEST
    c->pinch.direction=0;pinch_log(c,"CLUSTER_PINCH_READY");
#endif
    return 0;
}
static int stop(void *self,int session){
    (void)session;struct context *c=video_context(self);
#if CLUSTER_STARTUP_FOCUS
    cluster_start_focus_cancel(&c->startup_focus);
#endif
#if CLUSTER_SESSION_RECOVERY
    c->recovery.playing=0;
    cluster_recovery_clear_codec(&c->recovery);
    session_transport_inactive(c);
#endif
#if CLUSTER_PINCH_TEST
    pinch_finish(c);
#endif
    live_packet(c,3,0,0,0);c->config_loaded=2;note("CLUSTER_PLAYBACK_STOP");return 0;
}
static int build_pair(void *router){
#if CLUSTER_QUALITY_PROFILE
    if(!quality_ready){note("CLUSTER_QUALITY_REJECTED");return 0;}
#endif
    void **slots=(void**)((u8*)router+0x100);
    for(struct context *old=ctx;old;old=old->previous){
        if(old->router==router && slots[40]==old->video && slots[41]==old->input)return 1;
    }
    if(slots[40] || slots[41]){note("CLUSTER_SERVICE_ID_COLLISION");return 0;}
    /* Retain bounded generations: old callbacks can still be in flight, and
     * native router teardown must never free our mmap-owned objects. Reused
     * router addresses with empty slots receive a new private pair. */
    if(generations>=8){note("CLUSTER_GENERATION_LIMIT");return 0;}
    struct context *c=allocate_context();if(!c){note("CLUSTER_ALLOC_FAILED");return 0;}
    c->router=router;c->capture_fd=-1;c->live_fd=-1;c->transport_status_fd=-1;c->transport_wake_fd=-1;c->generation=generations+1;
    if(CLUSTER_RELIABLE_WORKER&&transport_mutex_init(c)){note("CLUSTER_RELIABLE_MUTEX_FAILED");return 0;}
    u64 *v=(u64*)(image_base()+0x279808),*input=(u64*)(image_base()+0x2798a8);
    for(int i=0;i<16;i++)c->video_vtable[i]=v[i];
    for(int i=0;i<8;i++)c->input_vtable[i]=input[i];
    for(int i=0;i<10;i++)c->callbacks[i]=(u64)&noop;
    c->handler=(u64)c->callbacks;
    c->video_vtable[0]=c->video_vtable[1]=(u64)&noop;
#if CLUSTER_STARTUP_FOCUS
    c->video_vtable[2]=(u64)&startup_focus_close;
    c->video_vtable[4]=(u64)&startup_focus_open;
    c->video_vtable[8]=(u64)&startup_focus_setup;
#endif
    c->video_vtable[7]=(u64)&video_discovery;
    c->video_vtable[9]=(u64)&codec;c->video_vtable[10]=(u64)&frame;
    c->video_vtable[11]=(u64)&start;c->video_vtable[12]=(u64)&stop;c->video_vtable[13]=(u64)&configuration;c->video_vtable[14]=(u64)&focus;
    PTR(c->video,0)=c->video_vtable;PTR(c->video,0x10)=router;
    U32(c->video,0x18)=40;U32(c->video,0x20)=3;U32(c->video,0x24)=0xffffffff;
    U32(c->video,0x28)=8;c->video[0x48]=1;PTR(c->video,0x58)=&c->handler;
    PTR(c->video,0x60)=c->configs;PTR(c->video,0x68)=c->configs;PTR(c->video,0x70)=c->configs+8;
    /* One source of configuration truth: stock setter -> stock discovery and
     * stock media setup; coded 1280x720 with 240 vertical margin. */
#if CLUSTER_QUALITY_PROFILE
    struct cluster_quality_geometry geometry=cluster_quality_geometry();
    int rc=FN(0xf6778,int(*)(void*,int,int,int,int,int,int,int,int))(
        c->video,(int)geometry.stock_resolution,30,0,(int)(geometry.height-(geometry.crop_bottom-geometry.crop_top)),
        (int)geometry.logical_dpi,(int)geometry.real_dpi,(int)geometry.decoder_depth,10000);
#else
    int rc=FN(0xf6778,int(*)(void*,int,int,int,int,int,int,int,int))(c->video,2,30,0,240,160,160,3,10000);
#endif
    if(rc!=0){note("CLUSTER_CONFIG_FAILED");return 0;}
    c->input_vtable[0]=c->input_vtable[1]=(u64)&noop;
    c->input_vtable[5]=(u64)&input_route;c->input_vtable[7]=(u64)&input_discovery;
    PTR(c->input,0)=c->input_vtable;PTR(c->input,0x10)=router;U32(c->input,0x18)=41;
    c->previous=ctx;ctx=c;__atomic_add_fetch(&generations,1,__ATOMIC_RELEASE);
    if(CLUSTER_RELIABLE_WORKER)for(struct context *old=c->previous;old;old=old->previous)transport_join(old);
    /* Both slots were checked before construction. Discovery is serialized by
     * the receiver; unsupported concurrent registry mutation remains untested. */
    slots[40]=c->video;slots[41]=c->input;
#ifdef DIAG_NAV_SNAPSHOT
    cluster_nav_reset(&c->navigation);
    c->navigation.generation=(uint16_t)c->generation;
    publish_navigation(&c->navigation);
#endif
    static const char path[]="/tmp/moi3-aa-cluster.capture";
    c->capture_fd=syscall6(56,(u64)-100,(u64)path,0x80801,0,0,0);
    if(c->capture_fd>=0){
        i64 end=syscall6(62,(u64)c->capture_fd,0,2,0,0,0);
        if(end!=0){syscall6(57,(u64)c->capture_fd,0,0,0,0,0);c->capture_fd=-1;note("CLUSTER_CAPTURE_NOT_EMPTY");}
        else {static const u8 head[16]={'M','O','I','3','C','L','S','T',1,0,0,0,0,0,0,0};
            if(syscall6(64,(u64)c->capture_fd,(u64)head,16,0,0,0)!=16){syscall6(57,(u64)c->capture_fd,0,0,0,0,0);c->capture_fd=-1;}
            else c->capture_bytes=16;}
    }
    note("CLUSTER_PAIR_REGISTERED");return 1;
}
static void discovery(void *router,void *response){
    int pair=CLUSTER_PROFILE==2 ? build_pair(router):0;
    FN(0x1050d8,void(*)(void*,void*))(router,response);
    if(CLUSTER_PROFILE<1)return;
    void **slots=(void**)((u8*)router+0x100);
    for(u32 id=0;id<255;id++){
        void *s=slots[id];if(!s)continue;
        u64 v=*(u64*)s;
        if(v==image_base()+0x279808 || v==image_base()+0x279658)tag_service(response,id,0,0);
    }
    note(pair?"CLUSTER_DISCOVERY_COMPLETE":"PRIMARY_METADATA_COMPLETE");
}
__attribute__((used,section(".text.cluster_init")))
void aacl_init(int argc,char **argv,char **envp){
    observer_init(argc,argv,envp);
#if CLUSTER_QUALITY_PROFILE
    quality_ready=load_active_quality()==0;
    note(quality_ready?"CLUSTER_QUALITY_APPLIED":"CLUSTER_QUALITY_REJECTED");
#endif
    if(CLUSTER_PROFILE>0)install(0x285858,0x1050d8,(void*)&discovery);
#if CLUSTER_SESSION_END
    install(0x287cb8,0x104ac8,(void*)&router_shutdown);
#endif
#if CLUSTER_SESSION_LIVENESS
    install(0x286f08,0x103328,(void*)&receiver_prepare_shutdown);
#endif
    note(CLUSTER_PROFILE==2?"PROFILE_CLUSTER":CLUSTER_PROFILE==1?"PROFILE_PRIMARY":"PROFILE_OBSERVE");
}
