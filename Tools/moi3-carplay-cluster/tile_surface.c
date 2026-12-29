/* NV12 upload and IVI/EGL setup adapted from the toolbox's cluster_surface.c. */
#include "carplay.h"
#include "tile_surface.h"
#include <string.h>
#include <wayland-client.h>
#include <wayland-egl.h>
#include <EGL/egl.h>
#include <GLES2/gl2.h>
#include "ivi-application-client-protocol.h"

static struct {
    struct wl_display *display;
    struct wl_registry *registry;
    struct wl_compositor *compositor;
    struct ivi_application *application;
    struct wl_surface *surface;
    struct ivi_surface *ivi;
    struct wl_egl_window *window;
    EGLDisplay egl;
    EGLContext context;
    EGLSurface drawable;
    GLuint program, textures[2];
    GLint position, uv;
} tile;

static void global(void *data, struct wl_registry *registry, uint32_t name,
                   const char *interface, uint32_t version)
{
    (void)data;
    (void)version;
    if (!strcmp(interface, "wl_compositor"))
        tile.compositor = wl_registry_bind(registry, name, &wl_compositor_interface, 1);
    else if (!strcmp(interface, "ivi_application"))
        tile.application = wl_registry_bind(registry, name, &ivi_application_interface, 1);
}

static void removed(void *data, struct wl_registry *registry, uint32_t name)
{
    (void)data;
    (void)registry;
    (void)name;
}

static void configured(void *data, struct ivi_surface *surface, int32_t width, int32_t height)
{
    (void)data;
    (void)surface;
    (void)width;
    (void)height;
}

static GLuint shader(GLenum type, const char *source)
{
    GLuint id = glCreateShader(type);
    glShaderSource(id, 1, &source, NULL);
    glCompileShader(id);
    GLint compiled = 0;
    glGetShaderiv(id, GL_COMPILE_STATUS, &compiled);
    if (compiled) return id;
    glDeleteShader(id);
    return 0;
}

static int prepare_textures(void)
{
    const char *vertex = "attribute vec2 p; attribute vec2 t; varying vec2 uv;"
                         "void main(){uv=t;gl_Position=vec4(p,0.,1.);}";
    const char *fragment = "precision mediump float; varying vec2 uv;"
                           "uniform sampler2D luma; uniform sampler2D chroma;"
                           "void main(){float y=1.16438*(texture2D(luma,uv).r-0.062745);"
                           "vec2 c=texture2D(chroma,uv).ra-vec2(0.501961);"
                           "gl_FragColor=vec4(y+1.59603*c.y,y-0.39176*c.x-0.81297*c.y,"
                           "y+2.01723*c.x,1.);}";
    GLuint vs = shader(GL_VERTEX_SHADER, vertex);
    GLuint fs = shader(GL_FRAGMENT_SHADER, fragment);
    if (!vs || !fs) return -1;
    tile.program = glCreateProgram();
    glAttachShader(tile.program, vs);
    glAttachShader(tile.program, fs);
    glLinkProgram(tile.program);
    glDeleteShader(vs);
    glDeleteShader(fs);
    GLint linked = 0;
    glGetProgramiv(tile.program, GL_LINK_STATUS, &linked);
    if (!linked) return -1;
    glUseProgram(tile.program);
    tile.position = glGetAttribLocation(tile.program, "p");
    tile.uv = glGetAttribLocation(tile.program, "t");
    if (tile.position < 0 || tile.uv < 0) return -1;
    glUniform1i(glGetUniformLocation(tile.program, "luma"), 0);
    glUniform1i(glGetUniformLocation(tile.program, "chroma"), 1);
    glGenTextures(2, tile.textures);
    for (unsigned i = 0; i < 2; ++i) {
        glActiveTexture(GL_TEXTURE0 + i);
        glBindTexture(GL_TEXTURE_2D, tile.textures[i]);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    }
    glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
    glViewport(0, 0, CP_TILE_WIDTH, CP_TILE_HEIGHT);
    return glGetError() == GL_NO_ERROR ? 0 : -1;
}

int tile_surface_open(void)
{
    static const struct wl_registry_listener registry_listener = {global, removed};
    static const struct ivi_surface_listener surface_listener = {configured};
    tile.display = wl_display_connect(NULL);
    if (!tile.display) return -1;
    tile.registry = wl_display_get_registry(tile.display);
    wl_registry_add_listener(tile.registry, &registry_listener, NULL);
    if (wl_display_roundtrip(tile.display) < 0 || !tile.compositor || !tile.application) return -1;
    tile.egl = eglGetDisplay((EGLNativeDisplayType)tile.display);
    if (tile.egl == EGL_NO_DISPLAY || !eglInitialize(tile.egl, NULL, NULL) ||
        !eglBindAPI(EGL_OPENGL_ES_API)) return -1;
    const EGLint attrs[] = {EGL_SURFACE_TYPE,EGL_WINDOW_BIT,EGL_RENDERABLE_TYPE,EGL_OPENGL_ES2_BIT,
                            EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,8,EGL_NONE};
    EGLConfig config;
    EGLint count;
    if (!eglChooseConfig(tile.egl, attrs, &config, 1, &count) || count != 1) return -1;
    const EGLint context[] = {EGL_CONTEXT_CLIENT_VERSION,2,EGL_NONE};
    tile.context = eglCreateContext(tile.egl, config, EGL_NO_CONTEXT, context);
    if (tile.context == EGL_NO_CONTEXT) return -1;
    tile.surface = wl_compositor_create_surface(tile.compositor);
    if (!tile.surface) return -1;
    tile.ivi = ivi_application_surface_create(tile.application, CP_TILE_SURFACE, tile.surface);
    if (!tile.ivi) return -1;
    ivi_surface_add_listener(tile.ivi, &surface_listener, NULL);
    tile.window = wl_egl_window_create(tile.surface, CP_TILE_WIDTH, CP_TILE_HEIGHT);
    if (!tile.window) return -1;
    tile.drawable = eglCreateWindowSurface(tile.egl, config, (EGLNativeWindowType)tile.window, NULL);
    if (tile.drawable == EGL_NO_SURFACE || !eglMakeCurrent(tile.egl, tile.drawable, tile.drawable, tile.context)) return -1;
    return prepare_textures();
}

int tile_surface_draw(const unsigned char *nv12, size_t bytes, unsigned width,
                      unsigned height, unsigned stride, unsigned slice_height)
{
    if (width != CP_TILE_WIDTH || height != CP_TILE_HEIGHT || stride < width || slice_height < height ||
        stride > 4096 || slice_height > 4096 || (stride & 1) || (slice_height & 1)) return -1;
    size_t luma_bytes = (size_t)stride * slice_height;
    if (bytes < luma_bytes * 3 / 2) return -1;
    glActiveTexture(GL_TEXTURE0);
    glTexImage2D(GL_TEXTURE_2D,0,GL_LUMINANCE,stride,slice_height,0,GL_LUMINANCE,GL_UNSIGNED_BYTE,nv12);
    glActiveTexture(GL_TEXTURE1);
    glTexImage2D(GL_TEXTURE_2D,0,GL_LUMINANCE_ALPHA,stride/2,slice_height/2,0,
                 GL_LUMINANCE_ALPHA,GL_UNSIGNED_BYTE,nv12+luma_bytes);
    const GLfloat positions[] = {-1,-1, 1,-1, -1,1, 1,1};
    GLfloat right = (GLfloat)width / stride, bottom = (GLfloat)height / slice_height;
    const GLfloat texcoords[] = {0,bottom, right,bottom, 0,0, right,0};
    glVertexAttribPointer(tile.position,2,GL_FLOAT,GL_FALSE,0,positions);
    glVertexAttribPointer(tile.uv,2,GL_FLOAT,GL_FALSE,0,texcoords);
    glEnableVertexAttribArray(tile.position);
    glEnableVertexAttribArray(tile.uv);
    glDrawArrays(GL_TRIANGLE_STRIP,0,4);
    return glGetError() == GL_NO_ERROR && eglSwapBuffers(tile.egl, tile.drawable) &&
           wl_display_dispatch_pending(tile.display) >= 0 ? 0 : -1;
}

void tile_surface_close(void)
{
    if (tile.egl != EGL_NO_DISPLAY) {
        eglMakeCurrent(tile.egl, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        if (tile.drawable != EGL_NO_SURFACE) eglDestroySurface(tile.egl, tile.drawable);
        if (tile.context != EGL_NO_CONTEXT) eglDestroyContext(tile.egl, tile.context);
        eglTerminate(tile.egl);
    }
    if (tile.window) wl_egl_window_destroy(tile.window);
    if (tile.ivi) ivi_surface_destroy(tile.ivi);
    if (tile.surface) wl_surface_destroy(tile.surface);
    if (tile.application) ivi_application_destroy(tile.application);
    if (tile.compositor) wl_compositor_destroy(tile.compositor);
    if (tile.registry) wl_registry_destroy(tile.registry);
    if (tile.display) wl_display_disconnect(tile.display);
}
