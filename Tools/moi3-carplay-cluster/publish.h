#ifndef CARPLAY_PUBLISH_H
#define CARPLAY_PUBLISH_H

#include <stdio.h>
#include <stdlib.h>
#include <sys/stat.h>
#include <unistd.h>

/* Readers must see the previous snapshot or the complete replacement. */
static int publish(const char *path, const void *data, size_t size)
{
    char tmp[256];
    if (snprintf(tmp, sizeof(tmp), "%s.XXXXXX", path) >= (int)sizeof(tmp)) return -1;
    int fd = mkstemp(tmp);
    if (fd < 0) return -1;
    int ok = write(fd, data, size) == (ssize_t)size && !fchmod(fd, 0644);
    if (close(fd) || !ok || rename(tmp, path)) {
        unlink(tmp);
        return -1;
    }
    return 0;
}

#endif
