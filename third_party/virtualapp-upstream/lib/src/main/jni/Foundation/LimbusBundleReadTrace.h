#pragma once
#include <cstring>

namespace limbus_bundle_trace {
struct Match {
    const char *asset;
    const char *storage;
    unsigned slot;
};

inline bool matches_bundle_name(const char *begin, const char *end, const char *asset) {
    const size_t prefix = 6; // p10807 / p11009
    static const char suffix[] = "_assets_all_";
    const size_t lead = prefix + sizeof(suffix) - 1;
    const size_t length = static_cast<size_t>(end - begin);
    if (length != lead + 32 && length != lead + 32 + 7) return false;
    if (std::memcmp(begin, asset, prefix) != 0 ||
            std::memcmp(begin + prefix, suffix, sizeof(suffix) - 1) != 0) return false;
    for (size_t i = lead; i < lead + 32; ++i) {
        const char c = begin[i];
        if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') ||
                (c >= 'A' && c <= 'F'))) return false;
    }
    return length == lead + 32 || std::memcmp(begin + lead + 32, ".bundle", 7) == 0;
}

inline Match classify(const char *path) {
    if (path == nullptr || path[0] != '/') return {nullptr, nullptr, 0};
    static const char *const targets[] = {"p10807", "p11009"};
    const char *last = std::strrchr(path, '/');
    const bool cache_leaf = last != nullptr && std::strcmp(last + 1, "__data") == 0;
    static const char marker[] = "/UnityCache/Shared/";
    if (cache_leaf) {
        const char *cache = std::strstr(path, marker);
        if (cache == nullptr) return {nullptr, nullptr, 0};
        const char *name = cache + sizeof(marker) - 1;
        const char *version = std::strchr(name, '/');
        if (version == nullptr || version >= last || version + 1 == last ||
                std::strchr(version + 1, '/') != last) return {nullptr, nullptr, 0};
        for (unsigned i = 0; i < 2; ++i) {
            if (matches_bundle_name(name, version, targets[i]))
                return {targets[i], "unity-cache", i * 2};
        }
    } else if (last != nullptr) {
        const char *name = last + 1;
        const size_t length = std::strlen(name);
        if (length < 7 || std::strcmp(name + length - 7, ".bundle") != 0)
            return {nullptr, nullptr, 0};
        for (unsigned i = 0; i < 2; ++i) {
            if (matches_bundle_name(name, name + length, targets[i]))
                return {targets[i], "bundle-file", i * 2 + 1};
        }
    }
    return {nullptr, nullptr, 0};
}
}
