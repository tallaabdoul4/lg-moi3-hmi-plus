/* Local secondary-map decoder. The sender owns transport and cluster routing. */
#define _GNU_SOURCE
#include "carplay.h"
#include "publish.h"
#include "tile_surface.h"
#include "OMX_Component.h"
#include <dlfcn.h>
#include <errno.h>
#include <poll.h>
#include <pthread.h>
#include <signal.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <time.h>

enum { INPUT = 0, OUTPUT = 1, MAX_BUFFERS = 64, WAIT_MS = 3000 };

struct buffers {
    OMX_BUFFERHEADERTYPE *slots[MAX_BUFFERS];
    unsigned char available[MAX_BUFFERS];
    unsigned count;
};

static struct {
    OMX_COMPONENTTYPE *component;
    pthread_mutex_t lock;
    struct buffers input, output;
    OMX_PARAM_PORTDEFINITIONTYPE format;
    OMX_STATETYPE state;
    int port_enabled, reconfigure, failed;
    int surface_open;
    long last_render, last_publish;
} decoder = {.lock = PTHREAD_MUTEX_INITIALIZER};

static volatile sig_atomic_t stopping;

static long monotonic_ms(void)
{
    struct timespec time;
    clock_gettime(CLOCK_MONOTONIC, &time);
    return time.tv_sec * 1000 + time.tv_nsec / 1000000;
}

static void stop(int signal_number)
{
    (void)signal_number;
    stopping = 1;
}

static void fail(const char *reason)
{
    fprintf(stderr, "CARPLAY_TILE_FAILED %s\n", reason);
    unlink(CP_TILE_LIVE);
    exit(EXIT_FAILURE);
}

static void check(OMX_ERRORTYPE status, const char *reason)
{
    if (status != OMX_ErrorNone) {
        fprintf(stderr, "CARPLAY_TILE OMX status=%#x\n", status);
        fail(reason);
    }
}

static OMX_ERRORTYPE event(OMX_HANDLETYPE handle, OMX_PTR context, OMX_EVENTTYPE kind,
                           OMX_U32 first, OMX_U32 second, OMX_PTR details)
{
    (void)handle;
    (void)context;
    (void)details;
    pthread_mutex_lock(&decoder.lock);
    if (kind == OMX_EventError) decoder.failed = 1;
    if (kind == OMX_EventCmdComplete && first == OMX_CommandStateSet) decoder.state = second;
    if (kind == OMX_EventCmdComplete && second == OUTPUT) {
        if (first == OMX_CommandPortEnable) decoder.port_enabled = 1;
        if (first == OMX_CommandPortDisable) decoder.port_enabled = 0;
    }
    if (kind == OMX_EventPortSettingsChanged && first == OUTPUT &&
        (second == 0 || second == OMX_IndexParamPortDefinition)) decoder.reconfigure = 1;
    pthread_mutex_unlock(&decoder.lock);
    return OMX_ErrorNone;
}

static OMX_ERRORTYPE returned(struct buffers *pool, OMX_BUFFERHEADERTYPE *buffer)
{
    pthread_mutex_lock(&decoder.lock);
    for (unsigned i = 0; i < pool->count; ++i) {
        if (pool->slots[i] != buffer) continue;
        pool->available[i] = 1;
        break;
    }
    pthread_mutex_unlock(&decoder.lock);
    return OMX_ErrorNone;
}

static OMX_ERRORTYPE input_done(OMX_HANDLETYPE handle, OMX_PTR context, OMX_BUFFERHEADERTYPE *buffer)
{
    (void)handle;
    (void)context;
    return returned(&decoder.input, buffer);
}

static OMX_ERRORTYPE output_done(OMX_HANDLETYPE handle, OMX_PTR context, OMX_BUFFERHEADERTYPE *buffer)
{
    (void)handle;
    (void)context;
    return returned(&decoder.output, buffer);
}

static void wait_transition(OMX_STATETYPE state, int port_enabled)
{
    long deadline = monotonic_ms() + WAIT_MS;
    for (;;) {
        pthread_mutex_lock(&decoder.lock);
        int ready = decoder.state == state && decoder.port_enabled == port_enabled;
        int failed = decoder.failed;
        pthread_mutex_unlock(&decoder.lock);
        if (failed || monotonic_ms() >= deadline) fail("decoder transition");
        if (ready) return;
        usleep(5000);
    }
}

static void command(OMX_COMMANDTYPE kind, OMX_U32 value)
{
    check(decoder.component->SendCommand(decoder.component, kind, value, NULL), "decoder command");
}

static OMX_PARAM_PORTDEFINITIONTYPE port_definition(OMX_U32 port)
{
    OMX_PARAM_PORTDEFINITIONTYPE definition = {.nSize = sizeof(definition),
        .nVersion = decoder.component->nVersion, .nPortIndex = port};
    check(decoder.component->GetParameter(decoder.component, OMX_IndexParamPortDefinition, &definition), "port definition");
    return definition;
}

static void allocate(struct buffers *pool, OMX_PARAM_PORTDEFINITIONTYPE definition)
{
    unsigned count = definition.nBufferCountActual;
    if (!count || count > MAX_BUFFERS || !definition.nBufferSize || definition.nBufferSize > (16u << 20))
        fail("decoder buffer declaration");
    pthread_mutex_lock(&decoder.lock);
    pool->count = count;
    pthread_mutex_unlock(&decoder.lock);
    for (unsigned i = 0; i < count; ++i) {
        OMX_BUFFERHEADERTYPE *buffer = NULL;
        check(decoder.component->AllocateBuffer(decoder.component, &buffer, definition.nPortIndex,
                                               NULL, definition.nBufferSize), "allocate buffer");
        pthread_mutex_lock(&decoder.lock);
        pool->slots[i] = buffer;
        pool->available[i] = 1;
        pthread_mutex_unlock(&decoder.lock);
    }
}

static OMX_BUFFERHEADERTYPE *claim(struct buffers *pool, unsigned index)
{
    pthread_mutex_lock(&decoder.lock);
    OMX_BUFFERHEADERTYPE *buffer = NULL;
    if (pool->available[index]) {
        buffer = pool->slots[index];
        pool->available[index] = 0;
    }
    pthread_mutex_unlock(&decoder.lock);
    return buffer;
}

static void free_buffers(struct buffers *pool, OMX_U32 port)
{
    unsigned remaining = pool->count;
    long deadline = monotonic_ms() + WAIT_MS;
    while (remaining) {
        for (unsigned i = 0; i < pool->count; ++i) {
            OMX_BUFFERHEADERTYPE *buffer = claim(pool, i);
            if (!buffer) continue;
            pthread_mutex_lock(&decoder.lock);
            pool->slots[i] = NULL;
            pthread_mutex_unlock(&decoder.lock);
            check(decoder.component->FreeBuffer(decoder.component, port, buffer), "free buffer");
            --remaining;
        }
        if (remaining && monotonic_ms() >= deadline) fail("decoder buffer reclaim");
        if (remaining) usleep(5000);
    }
}

static void draw(OMX_BUFFERHEADERTYPE *buffer)
{
    long now = monotonic_ms();
    if (!buffer->nFilledLen || now - decoder.last_render < 50) return;
    if (!decoder.surface_open) {
        if (tile_surface_open()) fail("open IVI displayable 7006");
        decoder.surface_open = 1;
    }
    OMX_VIDEO_PORTDEFINITIONTYPE format = decoder.format.format.video;
    if (format.eColorFormat != OMX_COLOR_FormatYUV420SemiPlanar ||
        buffer->nOffset > buffer->nAllocLen || buffer->nFilledLen > buffer->nAllocLen - buffer->nOffset ||
        tile_surface_draw(buffer->pBuffer + buffer->nOffset, buffer->nFilledLen, format.nFrameWidth,
                          format.nFrameHeight, format.nStride, format.nSliceHeight)) fail("present NV12 picture");
    decoder.last_render = now;
    if (!decoder.last_publish || now - decoder.last_publish >= 500) {
        if (publish(CP_TILE_LIVE, "1\n", 2)) fail("publish tile liveness");
        decoder.last_publish = now;
    }
}

static void pump(void)
{
    pthread_mutex_lock(&decoder.lock);
    int changed = decoder.reconfigure, failed = decoder.failed;
    decoder.reconfigure = 0;
    pthread_mutex_unlock(&decoder.lock);
    if (failed) fail("decoder callback");
    if (changed) {
        command(OMX_CommandPortDisable, OUTPUT);
        free_buffers(&decoder.output, OUTPUT);
        wait_transition(OMX_StateExecuting, 0);
        command(OMX_CommandPortEnable, OUTPUT);
        decoder.format = port_definition(OUTPUT);
        allocate(&decoder.output, decoder.format);
        wait_transition(OMX_StateExecuting, 1);
    }
    for (unsigned i = 0; i < decoder.output.count; ++i) {
        OMX_BUFFERHEADERTYPE *buffer = claim(&decoder.output, i);
        if (!buffer) continue;
        draw(buffer);
        buffer->nFilledLen = 0;
        buffer->nFlags = 0;
        check(decoder.component->FillThisBuffer(decoder.component, buffer), "return output buffer");
    }
}

static int feed(const unsigned char *data, unsigned bytes, OMX_U32 flags)
{
    long deadline = monotonic_ms() + WAIT_MS;
    while (!stopping) {
        pump();
        for (unsigned i = 0; i < decoder.input.count; ++i) {
            OMX_BUFFERHEADERTYPE *buffer = claim(&decoder.input, i);
            if (!buffer) continue;
            if (bytes > buffer->nAllocLen) fail("input exceeds decoder buffer");
            memcpy(buffer->pBuffer, data, bytes);
            buffer->nOffset = 0;
            buffer->nFilledLen = bytes;
            buffer->nFlags = flags | OMX_BUFFERFLAG_ENDOFFRAME;
            buffer->nTimeStamp = monotonic_ms() * 1000;
            check(decoder.component->EmptyThisBuffer(decoder.component, buffer), "submit input buffer");
            return 0;
        }
        if (monotonic_ms() >= deadline) fail("decoder input stalled");
        usleep(5000);
    }
    return -1;
}

static int receive(int fd, void *target, size_t bytes)
{
    unsigned char *next = target;
    long deadline = monotonic_ms() + WAIT_MS;
    while (bytes && !stopping && monotonic_ms() < deadline) {
        pump();
        struct pollfd input = {.fd = fd, .events = POLLIN};
        int ready = poll(&input, 1, 10);
        if (!ready || (ready < 0 && errno == EINTR)) continue;
        if (ready < 0) return -1;
        ssize_t got = recv(fd, next, bytes, MSG_DONTWAIT);
        if (got < 0 && (errno == EAGAIN || errno == EINTR)) continue;
        if (got <= 0) return -1;
        bytes -= got;
        next += got;
    }
    return bytes ? -1 : 0;
}

static int listen_local(void)
{
    struct sockaddr_un address = {.sun_family = AF_UNIX, .sun_path = CP_TILE_SOCKET};
    int listener = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    umask(0077);
    if (listener < 0 || bind(listener, (void *)&address, sizeof(address)) || listen(listener, 1)) fail("tile IPC listen");
    int peer = accept4(listener, NULL, NULL, SOCK_CLOEXEC);
    close(listener);
    unlink(CP_TILE_SOCKET);
    if (peer < 0 && !stopping) fail("tile IPC accept");
    return peer;
}

int main(void)
{
    struct sigaction action = {.sa_handler = stop};
    sigaction(SIGTERM, &action, NULL);
    sigaction(SIGINT, &action, NULL);
    int peer = listen_local();
    if (peer < 0) return 0;
    void *library = dlopen("/usr/lib64/libOmxCore.so", RTLD_NOW | RTLD_LOCAL);
    if (!library) fail("load OMX core");
    OMX_ERRORTYPE (*init)(void) = dlsym(library, "OMX_Init");
    OMX_ERRORTYPE (*deinit)(void) = dlsym(library, "OMX_Deinit");
    OMX_ERRORTYPE (*get)(OMX_HANDLETYPE *, OMX_STRING, OMX_PTR, OMX_CALLBACKTYPE *) = dlsym(library, "OMX_GetHandle");
    OMX_ERRORTYPE (*release)(OMX_HANDLETYPE) = dlsym(library, "OMX_FreeHandle");
    if (!init || !deinit || !get || !release) fail("resolve OMX core");
    check(init(), "OMX init");
    static OMX_CALLBACKTYPE callbacks = {event, input_done, output_done};
    OMX_HANDLETYPE handle;
    check(get(&handle, "OMX.qcom.video.decoder.avc", NULL, &callbacks), "open AVC decoder");
    decoder.component = handle;
    if (decoder.component->nSize < sizeof(OMX_COMPONENTTYPE)) fail("decoder ABI");
    decoder.port_enabled = 1;
    OMX_PARAM_PORTDEFINITIONTYPE input = port_definition(INPUT);
    input.format.video.nFrameWidth = input.format.video.nStride = CP_TILE_WIDTH;
    input.format.video.nFrameHeight = input.format.video.nSliceHeight = CP_TILE_HEIGHT;
    input.format.video.xFramerate = 30 << 16;
    check(decoder.component->SetParameter(handle, OMX_IndexParamPortDefinition, &input), "set input geometry");
    OMX_VIDEO_PARAM_PORTFORMATTYPE format = {.nSize = sizeof(format), .nVersion = decoder.component->nVersion,
        .nPortIndex = OUTPUT, .eColorFormat = OMX_COLOR_FormatYUV420SemiPlanar};
    check(decoder.component->SetParameter(handle, OMX_IndexParamVideoPortFormat, &format), "set linear NV12");
    command(OMX_CommandStateSet, OMX_StateIdle);
    allocate(&decoder.input, port_definition(INPUT));
    decoder.format = port_definition(OUTPUT);
    allocate(&decoder.output, decoder.format);
    wait_transition(OMX_StateIdle, 1);
    command(OMX_CommandStateSet, OMX_StateExecuting);
    wait_transition(OMX_StateExecuting, 1);

    static unsigned char config[CP_TILE_MAX_CONFIG], last_config[CP_TILE_MAX_CONFIG], frame[CP_TILE_MAX_FRAME];
    unsigned last_config_bytes = 0;
    struct cp_tile_frame header;
    if (send(peer, "R", 1, MSG_NOSIGNAL) == 1) {
        while (!receive(peer, &header, sizeof(header))) {
            if (header.config_bytes > sizeof(config) || !header.frame_bytes || header.frame_bytes > sizeof(frame) ||
                (!last_config_bytes && !header.config_bytes)) break;
            if (receive(peer, config, header.config_bytes) || receive(peer, frame, header.frame_bytes)) break;
            if (header.config_bytes && (last_config_bytes != header.config_bytes ||
                memcmp(last_config, config, header.config_bytes))) {
                if (feed(config, header.config_bytes, OMX_BUFFERFLAG_CODECCONFIG)) break;
                memcpy(last_config, config, header.config_bytes);
                last_config_bytes = header.config_bytes;
            }
            if (feed(frame, header.frame_bytes, 0)) break;
        }
    }
    close(peer);
    unlink(CP_TILE_LIVE);
    if (decoder.surface_open) tile_surface_close();
    command(OMX_CommandStateSet, OMX_StateIdle);
    wait_transition(OMX_StateIdle, 1);
    command(OMX_CommandStateSet, OMX_StateLoaded);
    free_buffers(&decoder.input, INPUT);
    free_buffers(&decoder.output, OUTPUT);
    wait_transition(OMX_StateLoaded, 1);
    check(release(handle), "close decoder");
    check(deinit(), "OMX deinit");
    dlclose(library);
    return 0;
}
