/* Host verification only: never writes members to the filesystem or executes them. */
#include "rar5_decoder.h"

#include <stdio.h>
#if defined(_WIN32)
#include <io.h>
#include <fcntl.h>
#endif

static int bytes(const void *data, size_t size) { return fwrite(data, 1, size, stdout) == size; }

static int number(uint64_t n) {
    unsigned char out[8];
    for (unsigned i = 0; i < sizeof(out); i++) out[i] = (unsigned char)(n >> (8 * i));
    return bytes(out, sizeof(out));
}

static int begin(void *unused, const char *name, size_t n, int64_t size, int directory) {
    (void)unused;
    return putchar('B') != EOF && number(n) && number((uint64_t)size) &&
        putchar(directory ? 1 : 0) != EOF && bytes(name, n);
}

static int block(void *unused, const void *data, size_t size) {
    (void)unused;
    return putchar('D') != EOF && number(size) && bytes(data, size);
}

static int end(void *unused) { (void)unused; return putchar('E') != EOF; }

int main(void) {
#if defined(_WIN32)
    if (_setmode(_fileno(stdin), _O_BINARY) < 0 || _setmode(_fileno(stdout), _O_BINARY) < 0)
        return 7;
#endif
    const struct bybus_rar5_sink sink = { begin, block, end, NULL };
#if defined(_WIN32)
    const int result = bybus_rar5_decode(_fileno(stdin), &sink);
#else
    const int result = bybus_rar5_decode(fileno(stdin), &sink);
#endif
    if (result != 0 || putchar('Z') == EOF || fflush(stdout) != 0) {
        fprintf(stderr, "RAR5 read proof failed: status %d\n", result);
        return result ? result : 8;
    }
    return 0;
}
