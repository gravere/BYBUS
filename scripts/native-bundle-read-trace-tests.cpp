#include "LimbusBundleReadTrace.h"
#include <cassert>
#include <cstdio>
#include <cstring>
using limbus_bundle_trace::classify;
int main() {
 const auto file=classify("/data/user/0/test/p10807_assets_all_6fcedd077873cdc4d02e2d004da38936.bundle");
 const auto cache=classify("/a/files/UnityCache/Shared/p10807_assets_all_6fcedd077873cdc4d02e2d004da38936/v0/__data");
 const auto philip=classify("/a/files/UnityCache/Shared/p11009_assets_all_49a5821b6328ef1b0057ef20ffee1d26.bundle/v7/__data");
 assert(file.asset && !strcmp(file.asset,"p10807") && file.slot==1 && !strcmp(file.storage,"bundle-file"));
 assert(cache.asset && !strcmp(cache.asset,"p10807") && cache.slot==0 && !strcmp(cache.storage,"unity-cache"));
 assert(philip.asset && !strcmp(philip.asset,"p11009") && philip.slot==2);
 assert(!classify(nullptr).asset);
 assert(!classify("p10807_assets_all_6fcedd077873cdc4d02e2d004da38936.bundle").asset);
 assert(!classify("/x/p10807_assets_all_6fcedd077873cdc4d02e2d004da3893g.bundle").asset);
 assert(!classify("/x/UnityCache/Shared/p10807_assets_all_6fcedd077873cdc4d02e2d004da38936/v/__info").asset);
 assert(!classify("/x/UnityCache/Shared/p10807_assets_all_6fcedd077873cdc4d02e2d004da38936/v/more/__data").asset);
 assert(!classify("/x/p10809_assets_all_6fcedd077873cdc4d02e2d004da38936.bundle").asset);
 puts("10 assertions passed");
}
