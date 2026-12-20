#include "rar5_decoder.h"

#include <archive.h>
#include <archive_entry.h>
#include <stdio.h>
#include <string.h>
#include <sys/stat.h>

#if defined(_WIN32)
#include <io.h>
#else
#include <fcntl.h>
#include <unistd.h>
#endif

#define MAX_ARCHIVE (INT64_C(1024) * 1024 * 1024)
#define MAX_MEMBER (INT64_C(256) * 1024 * 1024)
#define MAX_MEMBERS 10000
#define STREAM_BLOCK (64U * 1024U)

static int acceptable_fd(int fd) {
#if defined(_WIN32)
    struct _stat64 st;
    return _fstat64(fd, &st) == 0 && (st.st_mode & _S_IFMT) == _S_IFREG &&
        st.st_size >= 8 && st.st_size <= MAX_ARCHIVE && _lseeki64(fd, 0, SEEK_SET) == 0;
#else
    struct stat st;
    const int flags = fcntl(fd, F_GETFL);
    return flags >= 0 && (flags & O_ACCMODE) == O_RDONLY &&
        fstat(fd, &st) == 0 && S_ISREG(st.st_mode) &&
        st.st_size >= 8 && st.st_size <= MAX_ARCHIVE && lseek(fd, 0, SEEK_SET) == 0;
#endif
}

int bybus_rar5_decode(int fd, const struct bybus_rar5_sink *sink) {
    struct archive *reader;
    struct archive_entry *entry;
    int result = 2;
    int members = 0;
    int64_t total = 0;

    if (archive_version_number() != 3008011 || !sink || !sink->begin || !sink->write ||
        !sink->end || !acceptable_fd(fd))
        return 1;
    reader = archive_read_new();
    if (!reader)
        return 2;

    if (archive_read_support_filter_none(reader) != ARCHIVE_OK ||
        archive_read_support_format_rar5(reader) != ARCHIVE_OK ||
        archive_read_open_fd(reader, fd, STREAM_BLOCK) != ARCHIVE_OK)
        goto done;

    for (;;) {
        const int header_status = archive_read_next_header(reader, &entry);
        if (header_status == ARCHIVE_EOF && members > 0) {
            result = 0;
            break;
        }
        result = 3;
        if (header_status != ARCHIVE_OK || ++members > MAX_MEMBERS ||
            archive_format(reader) != ARCHIVE_FORMAT_RAR_V5 ||
            archive_filter_count(reader) != 1 ||
            archive_filter_code(reader, 0) != ARCHIVE_FILTER_NONE ||
            archive_entry_is_encrypted(entry) ||
            archive_entry_hardlink(entry) != NULL || archive_entry_symlink(entry) != NULL ||
            !archive_entry_size_is_set(entry))
            break;

        const int directory = archive_entry_filetype(entry) == AE_IFDIR;
        if (!directory && archive_entry_filetype(entry) != AE_IFREG)
            break;
        const int64_t size = archive_entry_size(entry);
        if (size < 0 || size > MAX_MEMBER || size > MAX_ARCHIVE - total ||
            (directory && size != 0))
            break;

        const char *path = archive_entry_pathname_utf8(entry);
        if (!path)
            break;
        const size_t name_bytes = strlen(path);
        if (!name_bytes || name_bytes > 1025)
            break;
        result = 4;
        if (!sink->begin(sink->context, path, name_bytes, size, directory))
            break;

        if (directory) {
            if (archive_read_data_skip(reader) != ARCHIVE_OK || !sink->end(sink->context))
                break;
            continue; /* A directory does not have a native data stream. */
        }
        int64_t consumed = 0;
        unsigned empty_blocks = 0;
        for (;;) {
            const void *block = NULL;
            size_t n = 0;
            la_int64_t offset = 0;
            const int data_status = archive_read_data_block(reader, &block, &n, &offset);
            if (data_status == ARCHIVE_EOF) {
                if (consumed != size)
                    goto done;
                break;
            }
            if (data_status != ARCHIVE_OK)
                goto done;
            if (!n) {
                /* The RAR5 decoder may queue a block without immediately returning it. */
                if (++empty_blocks > 32)
                    goto done;
                continue;
            }
            empty_blocks = 0;
            if (!block || offset != consumed || n > (uint64_t)(size - consumed))
                goto done;
            const unsigned char *bytes = block;
            while (n) {
                const size_t chunk = n < STREAM_BLOCK ? n : STREAM_BLOCK;
                if (!sink->write(sink->context, bytes, chunk))
                    goto done;
                bytes += chunk;
                consumed += (int64_t)chunk;
                n -= chunk;
            }
        }

        total += size;
        if (!sink->end(sink->context))
            break;
    }

done:
    if (archive_read_free(reader) != ARCHIVE_OK && result == 0)
        result = 5;
    return result;
}
