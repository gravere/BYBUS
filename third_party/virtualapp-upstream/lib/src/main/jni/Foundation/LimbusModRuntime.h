#pragma once
#include "LimbusRuntimeSymbols.h"
#include <cstddef>
namespace limbus_mods {
void configure(bool resources, bool appearances);
bool active();
// Only while verifying the already-qualified original cache source on this thread.
class StockCacheReadScope {
public:
    StockCacheReadScope();
    ~StockCacheReadScope();
    StockCacheReadScope(const StockCacheReadScope&)=delete;
    StockCacheReadScope& operator=(const StockCacheReadScope&)=delete;
};
const char *cacheReadPath(const char *path, int flags, char *output, size_t capacity);
void initialize(const limbus_runtime::Symbols &symbols);
#if defined(BYBUS_LOCAL_BATTLE_BUNDLE_TRACE)
void observeBattleOpen(const char *path, int flags, bool sidecar);
unsigned observedBattleOpens();
unsigned observedBattleSidecars();
#endif
}
