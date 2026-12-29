/* Decode a MOI3CLST capture or live stream using native Qualcomm OMX.
 * Optional exact-size cluster surface output. Native callbacks only publish ownership
 * changes; component calls and file writes stay on the main helper thread.
 */
#include <stdio.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <dlfcn.h>
#include <pthread.h>
#include <time.h>
#include <errno.h>
#include <sys/resource.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <sys/stat.h>
#include <signal.h>
#include "cluster_config_io.h"
#include "cluster_config_wire.h"
#include "cluster_live_settings.h"
#include "cluster_reliable.h"
#include "cluster_video_geometry.h"
#include <stdatomic.h>
static atomic_int callback_log_level;
static struct cluster_config runtime_config;
#if CLUSTER_QUALITY_PROFILE
static int load_active_quality(void){
 char bytes[17];
 int fd=open(CLUSTER_QUALITY_PATH,O_RDONLY|O_NOFOLLOW|O_NONBLOCK|O_CLOEXEC);
 if(fd<0)return errno==ENOENT?0:-1;
 struct stat st;ssize_t n=-1;
 if(!fstat(fd,&st)&&S_ISREG(st.st_mode))n=read(fd,bytes,sizeof(bytes));
 close(fd);
 return n>0&&n<=16?cluster_quality_parse(bytes,(unsigned)n,&runtime_config.quality):-1;
}
#endif
static void load_startup_config(void){
 if(cluster_config_load(CLUSTER_CONFIG_PATH,&runtime_config)<0)
  fprintf(stderr,"CONFIG_REJECTED keeping previous diagnostics\n");
 atomic_store(&callback_log_level,runtime_config.log_level);
}
static volatile sig_atomic_t dump_requested;
static volatile sig_atomic_t stop_requested;
static void request_dump(int signum){(void)signum;dump_requested=1;}
static void request_stop(int signum){(void)signum;stop_requested=1;}
#ifdef WITH_CLUSTER_SURFACE
#include "cluster_surface.h"
#include <sys/stat.h>
/* Give the routing supervisor time to restore the original source before the
 * compositor loses this surface, including on ordinary error exits. */
static void close_surface_after_grace(void){puts("SURFACE_CLOSING");fflush(stdout);sleep(3);cluster_surface_close();}
#endif
#include "omx-headers/OMX_Component.h"
#define MAX_IN 32
#define MAX_OUT 64
#define INIT(app,obj) do {memset(&(obj),0,sizeof(obj));(obj).nSize=sizeof(obj);(obj).nVersion=(app)->component->nVersion;}while(0)
struct App {
 OMX_COMPONENTTYPE *component;OMX_HANDLETYPE handle;
 pthread_mutex_t mutex;pthread_cond_t cond;
 OMX_BUFFERHEADERTYPE *inputs[MAX_IN],*outputs[MAX_OUT];
 unsigned char input_free[MAX_IN];
 uint64_t output_ready[MAX_OUT],output_order,pending_order;
 OMX_BUFFERHEADERTYPE *pending_output;
 unsigned ninput,noutput;OMX_U32 input_port,output_port;
 unsigned commands[5][8];OMX_STATETYPE state;
 int error,reconfigure,output_eos;unsigned frames,presented_frames,dump_index;
 struct cluster_settings_watch settings_watch;
 struct cluster_config desired_settings;int desired_valid;
 OMX_PARAM_PORTDEFINITIONTYPE output_def;
 const char *dump_path;
 pid_t guard_parent;
 int render,live_fd,live_started,live_codec;
 uint32_t live_generation,live_session,live_sequence;
 uint32_t reliable_generation,reliable_next,reliable_gap_target;
 int reliable_ready,reliable_recovering,reliable_aborted;
 int live_consumed;
 int config_pending,require_config;
 uint32_t config_generation,config_session,config_sequence;
 unsigned session_epoch;
 char restart_id[33];
 uint64_t render_next,progress_report_ms,idle_report_ms;
#ifdef CLUSTER_CARPLAY_INPUT
 uint64_t pacing_previous_ms,pacing_max_ms;
 unsigned pacing_intervals,pacing_over_40_ms,pacing_over_66_ms;
 int carplay_partial_record;
#endif
};
static void settings_wake(void *context){struct App *app=context;pthread_mutex_lock(&app->mutex);pthread_cond_signal(&app->cond);pthread_mutex_unlock(&app->mutex);}
static void notify_guard(struct App *app){
 const char *enabled=getenv("CLUSTER_LIVE_SETTINGS");
 if(enabled&&!strcmp(enabled,"1")&&app->guard_parent>1&&getppid()==app->guard_parent)kill(app->guard_parent,SIGUSR2);
}
static void apply_desired_settings(struct App *app){
 if(!app->desired_valid)return;
 struct cluster_config next=cluster_live_merge(runtime_config,&app->desired_settings);
 if(!memcmp(&next,&runtime_config,sizeof(next)))return;
 int image_changed=next.offset_x!=runtime_config.offset_x||next.offset_y!=runtime_config.offset_y||
  next.margin_top!=runtime_config.margin_top||next.margin_bottom!=runtime_config.margin_bottom||
  next.margin_left!=runtime_config.margin_left||next.margin_right!=runtime_config.margin_right||next.preserve_aspect_ratio!=runtime_config.preserve_aspect_ratio;
 int guard_changed=next.stall_timeout_seconds!=runtime_config.stall_timeout_seconds||next.restore_native_on_stop!=runtime_config.restore_native_on_stop||next.log_level!=runtime_config.log_level;
 runtime_config=next;atomic_store(&callback_log_level,next.log_level);if(!next.frame_dump_enabled)dump_requested=0;
#ifdef WITH_CLUSTER_SURFACE
 if(app->render&&(cluster_surface_set_config(&next)||(image_changed&&cluster_surface_redraw()))){fprintf(stderr,"LIVE_SETTINGS_SURFACE_FAILED\n");stop_requested=1;return;}
#else
 (void)image_changed;
#endif
 puts("LIVE_SETTINGS_APPLIED local image/diagnostics/guard; phone capabilities unchanged");
 if(guard_changed)notify_guard(app);
}
static void consume_settings_event(struct App *app){
 struct cluster_config desired;int updated=cluster_settings_watch_take(&app->settings_watch,&desired);
 if(updated<0){fprintf(stderr,"LIVE_SETTINGS_REJECTED keeping last valid settings\n");return;}
 if(updated){app->desired_settings=desired;app->desired_valid=1;apply_desired_settings(app);}
 if(app->settings_watch.started&&atomic_exchange(&app->settings_watch.routing_pending,0)){
  struct map_sources sources;int rc=map_sources_read(app->settings_watch.directory,&sources);
  if(rc<0)fprintf(stderr,"MAP_SOURCES_REJECTED keeping previous routes\n");
  else if(rc==0&&app->guard_parent>1&&getppid()==app->guard_parent)kill(app->guard_parent,SIGUSR2);
 }
 if(app->settings_watch.started&&atomic_exchange(&app->settings_watch.restart_pending,0)){
  char id[33];int rc=cluster_restart_read(app->settings_watch.directory,id);
  if(rc<0)fprintf(stderr,"MAP_RESTART_REJECTED\n");
  else if(!rc&&strcmp(app->restart_id,id)){
   memcpy(app->restart_id,id,sizeof(id));
#ifdef WITH_CLUSTER_SURFACE
   if(app->render&&cluster_surface_restart()){fprintf(stderr,"MAP_RESTART_FAILED\n");stop_requested=1;return;}
#endif
   printf("MAP_RESTART_DONE id=%s\n",id);notify_guard(app);
  }
 }
}
static uint64_t monotonic_ms(void){struct timespec t;clock_gettime(CLOCK_MONOTONIC,&t);return (uint64_t)t.tv_sec*1000+t.tv_nsec/1000000;}
static void check(OMX_ERRORTYPE rc,const char *what){if(rc){fprintf(stderr,"FAIL %s rc=%#x\n",what,rc);exit(3);}}
static void *symbol(void *lib,const char *name){void*p=dlsym(lib,name);if(!p){fprintf(stderr,"FAIL dlsym %s: %s\n",name,dlerror());exit(2);}return p;}
static OMX_ERRORTYPE on_event(OMX_HANDLETYPE h,OMX_PTR data,OMX_EVENTTYPE event,OMX_U32 a,OMX_U32 b,OMX_PTR info){
 (void)h;(void)info;struct App *app=data;pthread_mutex_lock(&app->mutex);
 if(atomic_load(&callback_log_level)>=2)printf("EVENT type=%u a=%#x b=%#x\n",event,a,b);
 if(event==OMX_EventError)app->error=(int)a;
 if(event==OMX_EventCmdComplete){if(a<5 && b<8)app->commands[a][b]++;if(a==OMX_CommandStateSet)app->state=(OMX_STATETYPE)b;}
 if(event==OMX_EventPortSettingsChanged && a==app->output_port && (b==0 || b==OMX_IndexParamPortDefinition))app->reconfigure=1;
 pthread_cond_broadcast(&app->cond);pthread_mutex_unlock(&app->mutex);return OMX_ErrorNone;
}
static OMX_ERRORTYPE on_empty(OMX_HANDLETYPE h,OMX_PTR data,OMX_BUFFERHEADERTYPE *buffer){
 (void)h;struct App*app=data;pthread_mutex_lock(&app->mutex);
 for(unsigned i=0;i<app->ninput;i++)if(app->inputs[i]==buffer){app->input_free[i]=1;break;}
 pthread_cond_broadcast(&app->cond);pthread_mutex_unlock(&app->mutex);return OMX_ErrorNone;
}
static OMX_ERRORTYPE on_fill(OMX_HANDLETYPE h,OMX_PTR data,OMX_BUFFERHEADERTYPE *buffer){
 (void)h;struct App*app=data;pthread_mutex_lock(&app->mutex);
 for(unsigned i=0;i<app->noutput;i++)if(app->outputs[i]==buffer){app->output_ready[i]=++app->output_order;break;}
 pthread_cond_broadcast(&app->cond);pthread_mutex_unlock(&app->mutex);return OMX_ErrorNone;
}
static void pause_events(struct App*app,unsigned delay_ms){
 struct timespec t;clock_gettime(CLOCK_REALTIME,&t);t.tv_nsec+=(long)delay_ms*1000000;if(t.tv_nsec>=1000000000){t.tv_sec++;t.tv_nsec-=1000000000;}
 pthread_mutex_lock(&app->mutex);int err=app->error;if(!err)pthread_cond_timedwait(&app->cond,&app->mutex,&t);err=app->error;pthread_mutex_unlock(&app->mutex);
 if(err){fprintf(stderr,"FAIL component error=%#x\n",err);exit(4);}
}
static unsigned command_count(struct App*app,OMX_COMMANDTYPE command,OMX_U32 value){
 if(command>=5 || value>=8){fprintf(stderr,"FAIL command bounds\n");exit(2);}
 pthread_mutex_lock(&app->mutex);unsigned result=app->commands[command][value];pthread_mutex_unlock(&app->mutex);return result;
}
static void wait_command(struct App*app,OMX_COMMANDTYPE command,OMX_U32 value,unsigned previous){
 uint64_t deadline=monotonic_ms()+5000;
 while(command_count(app,command,value)==previous){if(monotonic_ms()>deadline){fprintf(stderr,"FAIL command timeout command=%u value=%u\n",command,value);exit(5);}pause_events(app,100);}
}
static unsigned send_command(struct App*app,OMX_COMMANDTYPE cmd,OMX_U32 value){
 unsigned before=command_count(app,cmd,value);check(app->component->SendCommand(app->handle,cmd,value,NULL),"SendCommand");return before;
}
static OMX_PARAM_PORTDEFINITIONTYPE port_definition(struct App*app,OMX_U32 port){
 OMX_PARAM_PORTDEFINITIONTYPE def;INIT(app,def);def.nPortIndex=port;
 check(app->component->GetParameter(app->handle,OMX_IndexParamPortDefinition,&def),"GetPortDefinition");
 if(runtime_config.log_level>=2)printf("PORT %u dir=%u buffers=%u bytes=%u width=%u height=%u stride=%d slice=%u color=%#x\n",port,def.eDir,def.nBufferCountActual,def.nBufferSize,def.format.video.nFrameWidth,def.format.video.nFrameHeight,def.format.video.nStride,def.format.video.nSliceHeight,def.format.video.eColorFormat);
 return def;
}
static void allocate_outputs(struct App*app){
 app->output_def=port_definition(app,app->output_port);unsigned count=app->output_def.nBufferCountActual;
 if(!count || count>MAX_OUT || !app->output_def.nBufferSize || app->output_def.nBufferSize>16*1024*1024){fprintf(stderr,"FAIL output allocation bounds\n");exit(6);}
 app->noutput=count;
 for(unsigned i=0;i<count;i++){check(app->component->AllocateBuffer(app->handle,&app->outputs[i],app->output_port,NULL,app->output_def.nBufferSize),"AllocateOutput");app->output_ready[i]=1;}
}
/* The render path shares a thread with decoder input. In live mode, schedule
 * up to 20 swaps/s and give the decoder the intervening time to ingest video. */
enum { LIVE_FRAME_INTERVAL_MS=50 };
#ifdef WITH_CLUSTER_SURFACE
static void pace_render(struct App *app,uint64_t render_start){
 uint64_t resume=monotonic_ms()+10;
#if CLUSTER_QUALITY_PROFILE
 app->render_next=render_start+cluster_quality_interval_ms(runtime_config.quality.output_fps);
#else
 app->render_next=render_start+LIVE_FRAME_INTERVAL_MS;
#endif
 if(resume>app->render_next)app->render_next=resume;
}
#endif
static void present_output(struct App*app,OMX_BUFFERHEADERTYPE*buffer){
#ifdef WITH_CLUSTER_SURFACE
  if(app->render){
   uint64_t render_start=monotonic_ms();
   if(app->output_def.format.video.eColorFormat!=OMX_COLOR_FormatYUV420SemiPlanar){fprintf(stderr,"FAIL render requires linear NV12\n");exit(6);}
   if(app->live_fd<0){
    if(app->render_next>render_start && app->render_next-render_start<1000){struct timespec wait={0,(long)(app->render_next-render_start)*1000000};while(nanosleep(&wait,&wait) && errno==EINTR){}}
    app->render_next=monotonic_ms()+33;
   }
   if(cluster_surface_frame(buffer->pBuffer+buffer->nOffset,buffer->nFilledLen,
      app->output_def.format.video.nFrameWidth,app->output_def.format.video.nFrameHeight,
      (unsigned)app->output_def.format.video.nStride,app->output_def.format.video.nSliceHeight)){
     fprintf(stderr,"FAIL surface frame\n");exit(6);
   }
   if(app->live_fd>=0)pace_render(app,render_start);
  }
#endif
 /* Only a successful presentation advances the snapshot used by the guard. */
 uint64_t progress_now=monotonic_ms();
#ifdef CLUSTER_CARPLAY_INPUT
 if(app->render && app->pacing_previous_ms && progress_now>=app->pacing_previous_ms){
  uint64_t interval=progress_now-app->pacing_previous_ms;
  app->pacing_intervals++;
  app->pacing_over_40_ms+=(interval>40);
  app->pacing_over_66_ms+=(interval>66);
  if(interval>app->pacing_max_ms)app->pacing_max_ms=interval;
 }
 if(app->render)app->pacing_previous_ms=progress_now;
#endif
 if(!app->progress_report_ms || app->frames%60==0 || progress_now-app->progress_report_ms>=1000){
  app->progress_report_ms=progress_now;
  printf("%s frames=%u monotonic_ms=%llu timestamp=%lld\n",app->render?"PRESENTED":"DECODE_PROGRESS",app->frames,(unsigned long long)progress_now,(long long)buffer->nTimeStamp);
#ifdef CLUSTER_CARPLAY_INPUT
  if(app->pacing_intervals){
   printf("CARPLAY_PACING epoch=%u intervals=%u over_40_ms=%u over_66_ms=%u max_ms=%llu\n",
    app->session_epoch,app->pacing_intervals,app->pacing_over_40_ms,
    app->pacing_over_66_ms,(unsigned long long)app->pacing_max_ms);
   app->pacing_intervals=app->pacing_over_40_ms=app->pacing_over_66_ms=0;
   app->pacing_max_ms=0;
  }
#endif
 }
 app->presented_frames=app->frames;
}
static void record_output(struct App*app,OMX_BUFFERHEADERTYPE*buffer){
 if(buffer->nOffset>buffer->nAllocLen || buffer->nFilledLen>buffer->nAllocLen-buffer->nOffset){fprintf(stderr,"FAIL invalid output bounds\n");exit(6);}
 if(buffer->nFilledLen){
  unsigned index=app->frames++;
  if(runtime_config.log_level>=2 && (index<3 || index%60==0))printf("FRAME index=%u len=%u offset=%u alloc=%u flags=%#x ts=%lld\n",index,buffer->nFilledLen,buffer->nOffset,buffer->nAllocLen,buffer->nFlags,(long long)buffer->nTimeStamp);
  if(runtime_config.frame_dump_enabled && (index==app->dump_index || dump_requested)){
   dump_requested=0;
   FILE*f=fopen(app->dump_path,"wb");if(!f){perror("dump open");exit(7);}
   if(fwrite(buffer->pBuffer+buffer->nOffset,1,buffer->nFilledLen,f)!=buffer->nFilledLen){perror("dump write");exit(7);}fclose(f);
   printf("DUMP index=%u bytes=%u width=%u height=%u stride=%d slice=%u color=%#x path=%s\n",index,buffer->nFilledLen,app->output_def.format.video.nFrameWidth,app->output_def.format.video.nFrameHeight,app->output_def.format.video.nStride,app->output_def.format.video.nSliceHeight,app->output_def.format.video.eColorFormat,app->dump_path);
  }
 }
 if(!runtime_config.frame_dump_enabled)dump_requested=0;
 if(buffer->nFlags&OMX_BUFFERFLAG_EOS)app->output_eos=1;
}
static void process_output(struct App*app,OMX_BUFFERHEADERTYPE*buffer){
 record_output(app,buffer);
 if(buffer->nFilledLen)present_output(app,buffer);
}
/* Idle is healthy after the last submitted frame settles on the surface. */
static void report_live_idle(struct App*app,unsigned submitted){
#ifdef CLUSTER_CARPLAY_INPUT
 if(app->carplay_partial_record)return;
#endif
 if(app->live_fd<0 || !app->live_started || !app->progress_report_ms || submitted!=app->frames ||
    submitted!=app->presented_frames || app->pending_output)return;
 /* The guard reads /proc/uptime, which includes time spent suspended. */
 struct timespec boot_time;
 if(clock_gettime(CLOCK_BOOTTIME,&boot_time))return;
 uint64_t now=(uint64_t)boot_time.tv_sec*1000+boot_time.tv_nsec/1000000;
 if(now-app->idle_report_ms<1000)return;
 app->idle_report_ms=now;
 printf("LIVE_IDLE frames=%u submitted=%u boottime_ms=%llu\n",app->frames,submitted,(unsigned long long)now);
}
static void recycle_output(struct App*app,OMX_BUFFERHEADERTYPE*buffer){
 buffer->nFilledLen=0;buffer->nOffset=0;buffer->nFlags=0;
 check(app->component->FillThisBuffer(app->handle,buffer),"FillThisBuffer");
}
static void drain_outputs(struct App*app,int refill){
 uint64_t ready[MAX_OUT];
 pthread_mutex_lock(&app->mutex);
 memcpy(ready,app->output_ready,sizeof(ready));
 memset(app->output_ready,0,sizeof(app->output_ready));
 pthread_mutex_unlock(&app->mutex);
 int paced=app->render&&app->live_fd>=0&&app->noutput>1;
 for(unsigned i=0;i<app->noutput;i++){
  OMX_BUFFERHEADERTYPE *buffer=app->outputs[i];
  if(!ready[i] || !buffer)continue;
  if(paced){
   record_output(app,buffer);
   /* OMX callbacks record completion order independently of buffer slots. */
   if(buffer->nFilledLen&&ready[i]>app->pending_order){
    OMX_BUFFERHEADERTYPE *older=app->pending_output;
    app->pending_output=buffer;app->pending_order=ready[i];buffer=older;
   }
  }else process_output(app,buffer);
  if(buffer&&refill&&!app->output_eos)recycle_output(app,buffer);
 }
 if(app->pending_output && (!refill || app->output_eos || monotonic_ms()>=app->render_next)){
  OMX_BUFFERHEADERTYPE *buffer=app->pending_output;
  app->pending_output=NULL;
  present_output(app,buffer);
  if(refill&&!app->output_eos)recycle_output(app,buffer);
 }
}
static void reconfigure_output(struct App*app){
 pthread_mutex_lock(&app->mutex);app->reconfigure=0;pthread_mutex_unlock(&app->mutex);
 if(app->pending_output){
  present_output(app,app->pending_output);
  for(unsigned i=0;i<app->noutput;i++)if(app->outputs[i]==app->pending_output){
   app->pending_output->nFilledLen=0;
   pthread_mutex_lock(&app->mutex);app->output_ready[i]=1;pthread_mutex_unlock(&app->mutex);
   break;
  }
  app->pending_output=NULL;
 }
 if(runtime_config.log_level>=2)puts("RECONFIG_BEGIN");
 unsigned before=send_command(app,OMX_CommandPortDisable,app->output_port);uint64_t deadline=monotonic_ms()+5000;
 unsigned remaining=app->noutput;
 while(remaining){
  for(unsigned i=0;i<app->noutput;i++){
   pthread_mutex_lock(&app->mutex);int ready=app->output_ready[i];app->output_ready[i]=0;pthread_mutex_unlock(&app->mutex);
   if(!ready || !app->outputs[i])continue;
   process_output(app,app->outputs[i]);
   check(app->component->FreeBuffer(app->handle,app->output_port,app->outputs[i]),"FreeOutputReconfig");app->outputs[i]=NULL;remaining--;
  }
  if(remaining){if(monotonic_ms()>deadline){fprintf(stderr,"FAIL output reclaim timeout remaining=%u\n",remaining);exit(5);}pause_events(app,100);}
 }
 wait_command(app,OMX_CommandPortDisable,app->output_port,before);
 before=send_command(app,OMX_CommandPortEnable,app->output_port);allocate_outputs(app);wait_command(app,OMX_CommandPortEnable,app->output_port,before);
 drain_outputs(app,1);if(runtime_config.log_level>=2)puts("RECONFIG_END");
}

struct Record{uint32_t kind,size,session,reserved;uint64_t timestamp;};
_Static_assert(sizeof(struct Record)==24,"capture record ABI");
#ifndef CLUSTER_CARPLAY_INPUT
static int live_socket=-1;
static const char *live_path="/tmp/moi3-aa-cluster/live.sock";
static void close_live(void){if(live_socket>=0){close(live_socket);unlink(live_path);live_socket=-1;}}
static int open_live(void){
 struct sockaddr_un address={0};address.sun_family=AF_UNIX;strcpy(address.sun_path,live_path);
 int fd=socket(AF_UNIX,SOCK_DGRAM|SOCK_NONBLOCK|SOCK_CLOEXEC,0);
 if(fd<0){perror("live socket");exit(2);}
 int bytes=4*1024*1024;
 if(setsockopt(fd,SOL_SOCKET,SO_RCVBUF,&bytes,sizeof(bytes))){perror("receive buffer");exit(2);}
 /* Never unlink a socket belonging to another helper. Cleanup only our bind. */
 if(bind(fd,(struct sockaddr*)&address,sizeof(address))){perror("live bind");close(fd);exit(2);}
 live_socket=fd;
 if(chmod(live_path,0660)){perror("socket chmod");exit(2);}
 socklen_t length=sizeof(bytes);getsockopt(fd,SOL_SOCKET,SO_RCVBUF,&bytes,&length);
 printf("LIVE_READY path=%s receive_bytes=%d\n",live_path,bytes);return fd;
}
#endif
/* Keep the IPC socket/surface across projection generations. Flush returned
 * native buffers without presenting old output into the new session. */
static void reset_live_session(struct App *app){
 if(app->component){
  app->pending_output=NULL;app->render_next=0;
  unsigned input=send_command(app,OMX_CommandFlush,app->input_port);
  unsigned output=send_command(app,OMX_CommandFlush,app->output_port);
  wait_command(app,OMX_CommandFlush,app->input_port,input);
  wait_command(app,OMX_CommandFlush,app->output_port,output);
  pthread_mutex_lock(&app->mutex);
  for(unsigned i=0;i<app->ninput;i++)app->input_free[i]=1;
  for(unsigned i=0;i<app->noutput;i++)if(app->outputs[i]){
   app->outputs[i]->nFilledLen=0;app->outputs[i]->nOffset=0;app->outputs[i]->nFlags=0;app->output_ready[i]=1;
  }
  app->output_eos=0;app->reconfigure=0;pthread_mutex_unlock(&app->mutex);
 }
 app->live_started=0;app->live_codec=0;app->config_pending=0;
 app->session_epoch++;app->idle_report_ms=0;app->progress_report_ms=0;
#ifdef CLUSTER_CARPLAY_INPUT
 app->pacing_previous_ms=app->pacing_max_ms=0;
 app->pacing_intervals=app->pacing_over_40_ms=app->pacing_over_66_ms=0;
#endif
 printf("LIVE_SESSION_RESET epoch=%u cumulative_frames=%u\n",app->session_epoch,app->frames);
 fflush(stdout);notify_guard(app);
}
#ifdef CLUSTER_CARPLAY_INPUT
#include "carplay_input.h"
#else
static int read_live_once(struct App*app,struct Record*record,unsigned char*data){
 app->live_consumed=0;
 struct LiveHeader {uint32_t magic,kind,size,generation,session,sequence;uint64_t timestamp;} header;
 _Static_assert(sizeof(header)==32,"live header ABI");
 struct iovec vec[2]={{&header,sizeof(header)},{data,1048576}};
 struct sockaddr_un peer={0};
 struct msghdr message={0};message.msg_iov=vec;message.msg_iovlen=2;message.msg_name=&peer;message.msg_namelen=sizeof(peer);
 ssize_t n=recvmsg(app->live_fd,&message,MSG_DONTWAIT);
 if(n<0 && (errno==EAGAIN || errno==EWOULDBLOCK || errno==EINTR))return -1;
 if(n<0){perror("live receive");exit(8);}
 app->live_consumed=1;
 if((message.msg_flags&MSG_TRUNC) || n<(ssize_t)sizeof(header) || (header.magic!=0x314c434d&&header.magic!=CLUSTER_RELIABLE_MAGIC) ||
    header.kind>(header.magic==CLUSTER_RELIABLE_MAGIC?5U:4U) || header.size>1048576 || (size_t)n!=sizeof(header)+header.size){fprintf(stderr,"FAIL invalid live datagram\n");exit(8);}
 if(header.magic==CLUSTER_RELIABLE_MAGIC){
  if(message.msg_namelen<3||message.msg_namelen>sizeof(peer)||peer.sun_family!=AF_UNIX||peer.sun_path[0]){
   fprintf(stderr,"FAIL reliable producer address\n");exit(8);
  }
  if(header.generation<app->reliable_generation ||
     (app->reliable_aborted && header.generation==app->reliable_generation))return -1;
  if(header.kind==5){
   if(header.size)return -1;
   app->reliable_generation=header.generation;app->reliable_aborted=1;
   puts("LIVE_TRANSPORT_ABORTED waiting for fresh stream");
   reset_live_session(app);return -1;
  }
  if(!app->reliable_ready||header.generation>app->reliable_generation){
   if((header.kind!=4&&header.kind!=2)||header.sequence!=0){
    struct cluster_ack ack={CLUSTER_ACK_MAGIC,header.generation,header.session,0,1};
    sendto(app->live_fd,&ack,sizeof(ack),MSG_DONTWAIT|MSG_NOSIGNAL,(struct sockaddr*)&peer,message.msg_namelen);
    return -1;
   }
   app->reliable_ready=1;app->reliable_generation=header.generation;app->reliable_next=0;
   app->reliable_recovering=0;app->reliable_aborted=0;
  }
  unsigned retry=header.sequence>app->reliable_next;
  struct cluster_ack ack={CLUSTER_ACK_MAGIC,header.generation,header.session,app->reliable_next+(header.sequence==app->reliable_next),retry};
  ssize_t sent=sendto(app->live_fd,&ack,sizeof(ack),MSG_DONTWAIT|MSG_NOSIGNAL,(struct sockaddr*)&peer,message.msg_namelen);
  if(sent<0&&errno!=EAGAIN&&errno!=EWOULDBLOCK&&errno!=EINTR)fprintf(stderr,"RELIABLE_ACK_FAILED errno=%d\n",errno);
  if(header.sequence!=app->reliable_next){
   if(retry&&!app->reliable_recovering){
    app->reliable_recovering=1;app->reliable_gap_target=header.sequence;
    printf("LIVE_GAP_RETRY expected=%u received=%u\n",app->reliable_next,header.sequence);
   }
   return -1;
  }
  app->reliable_next++;
  if(app->reliable_recovering&&app->reliable_next>app->reliable_gap_target){
   app->reliable_recovering=0;printf("LIVE_GAP_RECOVERED next=%u\n",app->reliable_next);
  }
 }
 /* Accept a new prefix even when Stop from the previous stream was lost. */
 uint32_t previous=app->config_pending?app->config_generation:app->live_generation;
 if(header.generation<previous)return -1;
 int rollover=header.generation>previous && header.sequence==0 && (app->live_started||app->config_pending);
 if(header.kind==4){
  struct cluster_config snapshot;
  if(cluster_config_decode(data,header.size,&snapshot)){
   fprintf(stderr,"FAIL invalid configuration snapshot\n");exit(8);
  }
#if CLUSTER_QUALITY_PROFILE
   if(snapshot.quality.resolution!=runtime_config.quality.resolution ||
      snapshot.quality.output_fps!=runtime_config.quality.output_fps){
    fprintf(stderr,"FAIL configuration quality mismatch\n");exit(8);
   }
#endif
  if(rollover){
   printf("LIVE_GENERATION_REPLACED old=%u new=%u\n",previous,header.generation);
   reset_live_session(app);
  }
  if(app->live_started || app->config_pending){
   fprintf(stderr,"FAIL invalid or midstream configuration snapshot\n");exit(8);
  }
  runtime_config=snapshot;atomic_store(&callback_log_level,snapshot.log_level);
#ifdef WITH_CLUSTER_SURFACE
  if(app->render && cluster_surface_set_config(&snapshot)){fprintf(stderr,"FAIL surface snapshot\n");exit(8);}
#endif
  apply_desired_settings(app);
  app->config_pending=1;app->config_generation=header.generation;
  app->config_session=header.session;app->config_sequence=header.sequence;
  puts("CONNECTION_CONFIG_APPLIED");return -1;
 }
 if(rollover && header.kind==2 && !header.size && !app->require_config)reset_live_session(app);
 if(!app->live_started){
  if(header.kind!=2)return -1;
  if((app->require_config && !app->config_pending) || (app->config_pending &&
     (header.generation!=app->config_generation || header.session!=app->config_session ||
      header.sequence!=app->config_sequence+1))){
   fprintf(stderr,"FAIL missing or mismatched connection configuration\n");exit(8);
  }
  app->live_started=1;app->live_generation=header.generation;app->live_session=header.session;
  app->live_sequence=header.sequence;
  printf("LIVE_START generation=%u session=%u\n",header.generation,header.session);
 }
 if(header.generation!=app->live_generation || header.session!=app->live_session){fprintf(stderr,"FAIL live session changed; restart helper for new session\n");exit(8);}
 if(header.sequence!=app->live_sequence++){fprintf(stderr,"FAIL live packet gap expected=%u received=%u\n",app->live_sequence-1,header.sequence);exit(8);}
 if(header.kind>=2){
  if(header.size){fprintf(stderr,"FAIL nonempty live control record\n");exit(8);}
  if(header.kind==3){reset_live_session(app);puts("LIVE_WAITING_NEXT_SESSION");return -1;}
  return header.kind==3?0:-1;
 }
 if(header.kind==1)app->live_codec=1;
 if(!app->live_codec){fprintf(stderr,"FAIL video before codec\n");exit(8);}
 *record=(struct Record){header.kind,header.size,header.session,0,header.timestamp};return 1;
}
static int read_live(struct App*app,struct Record*record,unsigned char*data){
 /* Do not sleep once per duplicate/control record: drain a bounded batch so
  * an ACK retry cannot starve the next real access unit or fake an idle stream. */
 for(unsigned i=0;i<8;i++){
  int result=read_live_once(app,record,data);
  if(result!=-1||!app->live_consumed)return result;
 }
 return -1;
}
#endif
static int read_record(FILE *file,struct Record *record,unsigned char *data){
 for(;;){size_t n=fread(record,1,sizeof(*record),file);if(!n && feof(file))return 0;
  if(n!=sizeof(*record) || record->reserved || record->kind>2 || record->size>1048576){fprintf(stderr,"FAIL invalid capture record\n");exit(8);}
  if(fread(data,1,record->size,file)!=record->size){fprintf(stderr,"FAIL truncated capture\n");exit(8);}
  if(record->kind==2){if(record->size){fprintf(stderr,"FAIL invalid session record\n");exit(8);}continue;}
  return 1;
 }
}
int main(int argc,char **argv){
 runtime_config=cluster_config_defaults(1);
#ifdef CLUSTER_CARPLAY_INPUT
 const int allow_live_settings=0;
 if(argc==2&&(!strcmp(argv[1],"--map-sources")||!strcmp(argv[1],"--guard-settings-live")))return 2;
#else
 const int allow_live_settings=1;
#endif
 if(argc==2&&!strcmp(argv[1],"--map-sources")){
  int directory=open(CLUSTER_HMI_SETTINGS_DIR,O_RDONLY|O_DIRECTORY|O_NOFOLLOW|O_CLOEXEC);if(directory<0)return 2;
  struct map_sources sources;int rc=map_sources_read(directory,&sources);close(directory);if(rc)return 2;
  printf("%d %d\n",sources.cluster,sources.tile);return 0;
 }
 int settings_live=argc==2&&!strcmp(argv[1],"--guard-settings-live");
 int settings_only=argc==2 && (!strcmp(argv[1],"--guard-settings")||settings_live);
 int expects_snapshot=argc>1 && !strcmp(argv[1],"--live-guarded") &&
  (!getenv("CLUSTER_REQUIRE_CONFIG") || strcmp(getenv("CLUSTER_REQUIRE_CONFIG"),"0"));
#ifdef CLUSTER_CARPLAY_INPUT
 expects_snapshot=0; /* Receiver codec metadata is not an Android config snapshot. */
#endif
 if(settings_only || !expects_snapshot)load_startup_config();
 atomic_store(&callback_log_level,runtime_config.log_level);
 if(settings_only){
  if(settings_live){int directory=open(CLUSTER_HMI_SETTINGS_DIR,O_RDONLY|O_DIRECTORY|O_NOFOLLOW|O_CLOEXEC);if(directory<0||cluster_live_read(directory,CLUSTER_HMI_SETTINGS_NAME,&runtime_config)){if(directory>=0)close(directory);return 2;}close(directory);}
  printf("%d %d %d\n",runtime_config.stall_timeout_seconds,runtime_config.restore_native_on_stop,runtime_config.log_level);return 0;
 }
#if CLUSTER_QUALITY_PROFILE
 if(load_active_quality()){fprintf(stderr,"FAIL invalid active quality profile\n");return 2;}
 printf("QUALITY_PROFILE resolution=%u output_fps=%u\n",runtime_config.quality.resolution,runtime_config.quality.output_fps);
#endif
 if(argc<3 || argc>5 || (argc==5 && strcmp(argv[4],"--surface"))){fprintf(stderr,"usage: %s CAPTURE|--live|--live-guarded RAW_OUTPUT [FRAME_INDEX=250] [--surface]\n",argv[0]);return 2;}
 int guarded=!strcmp(argv[1],"--live-guarded");
 int live=guarded || !strcmp(argv[1],"--live"),render=argc==5;
#ifndef WITH_CLUSTER_SURFACE
 if(render){fprintf(stderr,"FAIL build lacks surface support\n");return 2;}
#endif
 alarm(guarded?0:(live?180:30));if(setpriority(PRIO_PROCESS,0,10))perror("setpriority");setvbuf(stdout,NULL,_IOLBF,0);
 if(signal(SIGUSR1,request_dump)==SIG_ERR || signal(SIGTERM,request_stop)==SIG_ERR || signal(SIGINT,request_stop)==SIG_ERR){perror("helper signal");return 2;}
 puts("DUMP_SIGNAL_READY");
 FILE*file=live?NULL:fopen(argv[1],"rb");if(!live && !file){perror("capture open");return 2;}
 unsigned char header[16];static const unsigned char expected[16]={'M','O','I','3','C','L','S','T',1,0,0,0,0,0,0,0};
 if(!live && (fread(header,1,16,file)!=16 || memcmp(header,expected,16))){fprintf(stderr,"FAIL invalid capture header\n");return 2;}
 void*lib=dlopen("/usr/lib64/libOmxCore.so",RTLD_NOW|RTLD_LOCAL);if(!lib){fprintf(stderr,"FAIL dlopen: %s\n",dlerror());return 2;}
 OMX_ERRORTYPE(*init)(void)=symbol(lib,"OMX_Init"),(*deinit)(void)=symbol(lib,"OMX_Deinit");
 OMX_ERRORTYPE(*get)(OMX_HANDLETYPE*,OMX_STRING,OMX_PTR,OMX_CALLBACKTYPE*)=symbol(lib,"OMX_GetHandle");
 OMX_ERRORTYPE(*release)(OMX_HANDLETYPE)=symbol(lib,"OMX_FreeHandle");
 struct App app={0};pthread_mutex_init(&app.mutex,NULL);pthread_cond_init(&app.cond,NULL);app.output_port=1;app.input_port=0;app.dump_path=argv[2];app.dump_index=argc>=4?(unsigned)strtoul(argv[3],NULL,10):250;app.live_fd=-1;app.render=render;app.guard_parent=getppid();
 if(live)atexit(close_live);
 app.require_config=guarded && (!getenv("CLUSTER_REQUIRE_CONFIG") || strcmp(getenv("CLUSTER_REQUIRE_CONFIG"),"0"));
#ifdef WITH_CLUSTER_SURFACE
 if(render){
  atexit(close_surface_after_grace);
  if(cluster_surface_open(7005)||cluster_surface_set_config(&runtime_config))return 6;
 }
#endif
 check(init(),"OMX_Init");OMX_CALLBACKTYPE cb={on_event,on_empty,on_fill};check(get(&app.handle,"OMX.qcom.video.decoder.avc",&app,&cb),"OMX_GetHandle");app.component=app.handle;
 if(app.component->nSize<sizeof(OMX_COMPONENTTYPE)){fprintf(stderr,"FAIL component ABI size\n");return 2;}
 printf("ABI component=%u buffer=%zu portdef=%zu version=%#x\n",app.component->nSize,sizeof(OMX_BUFFERHEADERTYPE),sizeof(OMX_PARAM_PORTDEFINITIONTYPE),app.component->nVersion.nVersion);
 OMX_PARAM_PORTDEFINITIONTYPE in=port_definition(&app,app.input_port);
#if CLUSTER_QUALITY_PROFILE
 struct cluster_quality_geometry geometry=cluster_quality_geometry();
 in.format.video.nFrameWidth=geometry.width;in.format.video.nFrameHeight=geometry.height;
 in.format.video.nStride=geometry.width;in.format.video.nSliceHeight=geometry.height;
 in.format.video.xFramerate=30<<16;
#else
 in.format.video.nFrameWidth=1280;in.format.video.nFrameHeight=CLUSTER_CODED_HEIGHT;in.format.video.nStride=1280;in.format.video.nSliceHeight=CLUSTER_CODED_HEIGHT;in.format.video.xFramerate=30<<16;
#endif
 check(app.component->SetParameter(app.handle,OMX_IndexParamPortDefinition,&in),"SetInputResolution");
 OMX_VIDEO_PARAM_PORTFORMATTYPE fmt;INIT(&app,fmt);fmt.nPortIndex=app.output_port;fmt.nIndex=0;fmt.eColorFormat=OMX_COLOR_FormatYUV420SemiPlanar;
 check(app.component->SetParameter(app.handle,OMX_IndexParamVideoPortFormat,&fmt),"SetLinearNV12");
 in=port_definition(&app,app.input_port);app.ninput=in.nBufferCountActual;
 if(!app.ninput || app.ninput>MAX_IN || !in.nBufferSize || in.nBufferSize>16*1024*1024){fprintf(stderr,"FAIL input allocation bounds\n");return 6;}
 unsigned command=send_command(&app,OMX_CommandStateSet,OMX_StateIdle);
 for(unsigned i=0;i<app.ninput;i++){check(app.component->AllocateBuffer(app.handle,&app.inputs[i],app.input_port,NULL,in.nBufferSize),"AllocateInput");app.input_free[i]=1;}
 allocate_outputs(&app);wait_command(&app,OMX_CommandStateSet,OMX_StateIdle,command);
 command=send_command(&app,OMX_CommandStateSet,OMX_StateExecuting);wait_command(&app,OMX_CommandStateSet,OMX_StateExecuting,command);
 app.settings_watch.fd=app.settings_watch.directory=-1;
 if(guarded&&allow_live_settings&&getenv("CLUSTER_LIVE_SETTINGS")&&!strcmp(getenv("CLUSTER_LIVE_SETTINGS"),"1")){
  if(cluster_settings_watch_start(&app.settings_watch,CLUSTER_HMI_SETTINGS_DIR,CLUSTER_HMI_SETTINGS_NAME,settings_wake,&app))fprintf(stderr,"LIVE_SETTINGS_WATCH_UNAVAILABLE errno=%d\n",errno);
  else puts("LIVE_SETTINGS_WATCH_READY inotify; no file polling");
 }
 unsigned char*data=malloc(1048576);if(!data)return 6;
 /* Boot releases AA when this socket appears. Be ready to drain the
  * stream prefix before the producer can start filling its send window. */
 if(live && !stop_requested)app.live_fd=open_live();
 unsigned submitted=0,session_epoch=app.session_epoch;int sent_eos=0;uint64_t start=monotonic_ms(),deadline=guarded?0:start+(live?150000:20000);
 while(!app.output_eos && !stop_requested){
  consume_settings_event(&app);
  if(deadline && monotonic_ms()>deadline){fprintf(stderr,"FAIL decode timeout frames=%u submitted=%u\n",app.frames,submitted);return 5;}
  pthread_mutex_lock(&app.mutex);int changing=app.reconfigure;pthread_mutex_unlock(&app.mutex);
  if(changing)reconfigure_output(&app);else drain_outputs(&app,1);
  if(app.output_eos)break;
  int progress=0;
  for(unsigned i=0;i<app.ninput && !sent_eos;i++){
   pthread_mutex_lock(&app.mutex);int ready=app.input_free[i];if(ready)app.input_free[i]=0;pthread_mutex_unlock(&app.mutex);if(!ready)continue;
   OMX_BUFFERHEADERTYPE*b=app.inputs[i];struct Record record;int have=live?read_live(&app,&record,data):read_record(file,&record,data);
   if(session_epoch!=app.session_epoch){session_epoch=app.session_epoch;submitted=app.frames;sent_eos=0;}
   if(have<0){pthread_mutex_lock(&app.mutex);app.input_free[i]=1;pthread_mutex_unlock(&app.mutex);break;}
   b->nOffset=0;b->nFilledLen=have?record.size:0;b->nFlags=have?OMX_BUFFERFLAG_ENDOFFRAME:OMX_BUFFERFLAG_EOS;b->nTimeStamp=have?(OMX_TICKS)record.timestamp:0;
   if(have){if(record.size>b->nAllocLen){fprintf(stderr,"FAIL input frame exceeds buffer\n");return 6;}memcpy(b->pBuffer,data,record.size);if(record.kind==1)b->nFlags|=OMX_BUFFERFLAG_CODECCONFIG;else submitted++;}
   else sent_eos=1;
   check(app.component->EmptyThisBuffer(app.handle,b),"EmptyThisBuffer");progress=1;
  }
  if(!progress){report_live_idle(&app,submitted);pause_events(&app,app.live_started?10:100);}
 }
 cluster_settings_watch_stop(&app.settings_watch);
 printf("DECODE_DONE submitted=%u frames=%u elapsed_ms=%llu\n",submitted,app.frames,(unsigned long long)(monotonic_ms()-start));
 command=send_command(&app,OMX_CommandStateSet,OMX_StateIdle);wait_command(&app,OMX_CommandStateSet,OMX_StateIdle,command);drain_outputs(&app,0);
 command=send_command(&app,OMX_CommandStateSet,OMX_StateLoaded);
 for(unsigned i=0;i<app.ninput;i++)check(app.component->FreeBuffer(app.handle,app.input_port,app.inputs[i]),"FreeInput");
 for(unsigned i=0;i<app.noutput;i++)if(app.outputs[i])check(app.component->FreeBuffer(app.handle,app.output_port,app.outputs[i]),"FreeOutput");
 wait_command(&app,OMX_CommandStateSet,OMX_StateLoaded,command);check(release(app.handle),"FreeHandle");check(deinit(),"OMX_Deinit");dlclose(lib);free(data);if(file)fclose(file);
 return stop_requested || app.frames>app.dump_index?0:9;
}
