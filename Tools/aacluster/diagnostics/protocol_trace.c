/* Protocol-only MOI3 observer. No secondary display or renderer changes.
 * Exact stock libreceiver MD5: 75f7cc58afcef35670dcfbd148f23618.
 * Hooks self-PLT GOT entries, forwarding to their unmodified stock functions.
 * DIAG_SUPPRESS_UNEXPECTED is a separate experimental variable (default off).
 */
typedef unsigned char u8;
typedef unsigned short u16;
typedef unsigned int u32;
typedef unsigned long u64;
typedef long i64;
extern u8 __blob_base[];
#ifdef DIAG_TRANSLATE_NAV_EXTENSIONS
static void translate_navigation(void *endpoint,u16 id,const u8 *wire,u64 size);
#endif
__attribute__((section(".rodata.cfg")))
static volatile const u64 SEG_VADDR = 0xA11CEB10B10B10A1UL;
__attribute__((used, section(".data.rw")))
static struct {
    u64 marker;
    i64 fd;
    u32 sequence;
    u32 dump_id;
    u32 frames[2][256];
    u16 events[2][256];
    u16 last_rx[256];
} state = { .marker = 0xD474B10B10B1D474UL, .fd = -1, .sequence = 0 };

static i64 syscall6(u64 n,u64 a,u64 b,u64 c,u64 d,u64 e,u64 f)
{
    register u64 x8 asm("x8")=n;
    register u64 x0 asm("x0")=a;
    register u64 x1 asm("x1")=b;
    register u64 x2 asm("x2")=c;
    register u64 x3 asm("x3")=d;
    register u64 x4 asm("x4")=e;
    register u64 x5 asm("x5")=f;
    asm volatile("svc #0" : "+r"(x0) : "r"(x8),"r"(x1),"r"(x2),"r"(x3),"r"(x4),"r"(x5) : "memory");
    return (i64)x0;
}
static u64 image_base(void)
{
    u64 here;
    asm volatile("adr %0, __blob_base" : "=r"(here));
    return here-SEG_VADDR;
}
struct line { char b[512]; u32 n; };
static void str(struct line *l,const char *s)
{
    while (*s && l->n<sizeof(l->b)-2) l->b[l->n++]=*s++;
}
static void number(struct line *l,u64 n)
{
    char tmp[20];int count=0;
    do {tmp[count++]=(char)('0'+n%10);n/=10;} while(n && count<20);
    while(count && l->n<sizeof(l->b)-2) l->b[l->n++]=tmp[--count];
}
static void signed_number(struct line *l,int n)
{
    if(n<0){str(l,"-");number(l,(u64)(-(i64)n));} else number(l,(u64)n);
}
static void hex(struct line *l,const u8 *p,u64 n)
{
    static const char digits[]="0123456789abcdef";
    for(u64 i=0;i<n && l->n+3<sizeof(l->b)-2;i++){
        l->b[l->n++]=digits[p[i]>>4];l->b[l->n++]=digits[p[i]&15];
    }
}
static void emit(struct line *l)
{
    if(l->n>=sizeof(l->b))return;
    l->b[l->n++]='\n';
    if(state.fd>=0) (void)syscall6(64,(u64)state.fd,(u64)l->b,l->n,0,0,0);
}
static void begin(struct line *l,const char *name)
{
    l->n=0;number(l,__atomic_add_fetch(&state.sequence,1,__ATOMIC_RELAXED));
    str(l," ");str(l,name);
}
static u16 message_id(const u8 *p,u64 n)
{
    return p && n>=2 ? (u16)(((u16)p[0]<<8)|p[1]) : 0xffff;
}
static void dump_discovery(u8 channel,const u8 *p,u64 n)
{
    struct line l;
    if(n>8192){begin(&l,"BLOB_TOO_LARGE");str(&l," len=");number(&l,n);emit(&l);return;}
    u32 group=__atomic_add_fetch(&state.dump_id,1,__ATOMIC_RELAXED);
    for(u64 off=0;off<n;off+=96){
        begin(&l,"BLOB");str(&l," group=");number(&l,group);
        str(&l," channel=");number(&l,channel);str(&l," total=");number(&l,n);
        str(&l," offset=");number(&l,off);str(&l," hex=");
        hex(&l,p+off,n-off<96?n-off:96);emit(&l);
    }
}
static void packet(int tx,void *router,u8 channel,const u8 *p,u64 n)
{
    u16 id=message_id(p,n);u32 count;
    if(!tx)state.last_rx[channel]=id;
    if(id==0){
        count=__atomic_add_fetch(&state.frames[tx][channel],1,__ATOMIC_RELAXED);
        if(count!=1 && count!=30 && count%120)return;
    }else{
        count=__atomic_add_fetch(&state.events[tx][channel],1,__ATOMIC_RELAXED);
        if(count>128 && count%1024)return;
    }
    struct line l;begin(&l,tx?"TX":"RX");
    str(&l," channel=");number(&l,channel);
    str(&l," service=");number(&l,router?((u8*)router)[channel]:255);
    str(&l," id=");number(&l,id);str(&l," len=");number(&l,n);
    str(&l," count=");number(&l,count);str(&l," hex=");
    hex(&l,p,n<(id==0?24UL:96UL)?n:(id==0?24UL:96UL));emit(&l);
    if(tx && id==6)dump_discovery(channel,p,n);
}
static u64 rx_hook(void *router,u8 channel,const void *shared)
{
    if(shared){
        const u8 *io=*(const u8 *const*)((const u8*)shared+8);
        if(io){
            u64 off=*(const u64*)(io+0x10),limit=*(const u64*)(io+0x18);
            const u8 *base=*(const u8 *const*)io;
            if(base && off<=limit && limit-off<=0x100000)
            {
                packet(0,router,channel,base+off,limit-off);
#ifdef DIAG_IGNORE_NAV_EXTENSIONS
                /* Actual AAP1.7 traces show these newer navigation notifications
                 * rejected by the old NavigationStatusEndpoint, followed by
                 * link stalls. Accept-and-ignore only these unsupported kinds,
                 * on a channel mapped to the verified native navigation class.
                 * Leave supported legacy navigation and all other errors alone.
                 */
                u16 id=message_id(base+off,limit-off);
                u8 service=((const u8*)router)[channel];
                if((id==0x8006 || id==0x8007
#ifdef DIAG_NAV_SNAPSHOT
                    || id==0x8003
#endif
                   ) && service!=255){
                    const u64 *endpoint=*(const u64 *const*)((const u8*)router+0x100+(u64)service*8);
                    if(endpoint && *(const u64*)(endpoint[0]+5*8)==image_base()+0xfce20){
#ifdef DIAG_NAV_SNAPSHOT
                        observe_navigation(router,id,base+off+2,limit-off-2);
                        if(id==0x8003)return ((u64(*)(void*,u8,const void*))(image_base()+0x104e28))(router,channel,shared);
#endif
#ifdef DIAG_TRANSLATE_NAV_EXTENSIONS
                        translate_navigation((void*)endpoint,id,base+off+2,limit-off-2);
#else
                        struct line l;begin(&l,"NAV_EXTENSION_IGNORED");
                        str(&l," channel=");number(&l,channel);str(&l," id=");number(&l,id);emit(&l);
#endif
                        return 0;
                    }
                }
#endif
            }
        }
    }
    return ((u64(*)(void*,u8,const void*))(image_base()+0x104e28))(router,channel,shared);
}
#ifdef DIAG_RX_WRAPPER
static u64 DIAG_RX_WRAPPER(void *router,u8 channel,const void *shared);
#endif
static u64 tx_hook(void *router,u8 channel,void *p,u64 n)
{
    if(p && n<=0x100000)packet(1,router,channel,(const u8*)p,n);
    return ((u64(*)(void*,u8,void*,u64))(image_base()+0x105038))(router,channel,p,n);
}
static u64 unexpected_hook(void *router,u8 channel)
{
    struct line l;begin(&l,"UNEXPECTED");str(&l," channel=");number(&l,channel);
    str(&l," service=");number(&l,((u8*)router)[channel]);
    str(&l," last_rx_id=");number(&l,state.last_rx[channel]);
#ifdef DIAG_SUPPRESS_UNEXPECTED
    str(&l," action=suppress");emit(&l);return 0;
#else
    str(&l," action=stock");emit(&l);
    return ((u64(*)(void*,u8))(image_base()+0x104d60))(router,channel);
#endif
}
static int open_hook(void *router,u8 channel,const void *request)
{
    u32 service=request?*(const u32*)((const u8*)request+0x24):0xffffffffu;
    int rc=((int(*)(void*,u8,const void*))(image_base()+0x104b48))(router,channel,request);
    struct line l;begin(&l,"OPEN");str(&l," channel=");number(&l,channel);
    str(&l," requested_service=");number(&l,service);str(&l," rc=");signed_number(&l,rc);
    emit(&l);return rc;
}
static u64 version_hook(void *self,void *p,u64 n)
{
    struct line l;begin(&l,"VERSION_RESPONSE");str(&l," len=");number(&l,n);
    str(&l," hex=");if(p)hex(&l,(const u8*)p,n<16?n:16);emit(&l);
    return ((u64(*)(void*,void*,u64))(image_base()+0xeba70))(self,p,n);
}
static void install(u64 got,u64 original,void *hook)
{
    u64 base=image_base(),*slot=(u64*)(base+got),page=(base+got)&~4095UL;
    struct line l;begin(&l,"INSTALL");str(&l," got=");number(&l,got);
    if(*slot!=base+original){str(&l," mismatch");emit(&l);return;}
    if(syscall6(226,page,4096,3,0,0,0)){str(&l," mprotect_failed");emit(&l);return;}
    *slot=(u64)hook;
    (void)syscall6(226,page,4096,1,0,0,0);
    str(&l," ok");emit(&l);
}
__attribute__((used,section(".text.init")))
void aacl_init(int argc,char **argv,char **envp)
{
    static const char logpath[]="/tmp/aacl_protocol.log";
    /* Pre-create and label this file before service start. No blocking opens. */
    state.fd=syscall6(56,(u64)-100,(u64)logpath,0x80c01,0,0,0);
#ifdef DIAG_RX_WRAPPER
    install(0x286f10,0x104e28,(void*)&DIAG_RX_WRAPPER);
#else
    install(0x286f10,0x104e28,(void*)&rx_hook);
#endif
    install(0x288048,0x105038,(void*)&tx_hook);
    install(0x286eb0,0x104d60,(void*)&unexpected_hook);
    install(0x2889f0,0x104b48,(void*)&open_hook);
    install(0x2892d8,0xeba70,(void*)&version_hook);
    struct line l;begin(&l,"READY");
#ifdef DIAG_SUPPRESS_UNEXPECTED
    str(&l," suppress=1");
#else
    str(&l," suppress=0");
#endif
    emit(&l);
    ((void(*)(int,char**,char**))(image_base()+0xd7380))(argc,argv,envp);
}
