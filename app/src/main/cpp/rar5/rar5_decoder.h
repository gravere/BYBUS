#ifndef BYBUS_RAR5_DECODER_H
#define BYBUS_RAR5_DECODER_H

#include <stddef.h>
#include <stdint.h>

/* Decompression only. A validated, read-only regular-file descriptor is borrowed.
 * Callbacks never receive archive instructions, links, modes, or extraction paths. */
struct bybus_rar5_sink {
    int (*begin)(void *, const char *, size_t, int64_t, int);
    int (*write)(void *, const void *, size_t);
    int (*end)(void *);
    void *context;
};

int bybus_rar5_decode(int fd, const struct bybus_rar5_sink *sink);

#endif
