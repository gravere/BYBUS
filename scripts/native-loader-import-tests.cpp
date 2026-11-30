#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusLoaderImport.h"
#include "../third_party/virtualapp-upstream/lib/src/main/jni/Substrate/And64InlineHook.hpp"
#include <atomic>
#include <cstdio>
#include <thread>
#include <cerrno>
#include <fcntl.h>
#include <sys/syscall.h>
#include <sys/mman.h>
#include <unistd.h>

static limbus_loader::Lookup original=nullptr;
static std::atomic<unsigned> calls{0},callers{0};
static void *replacement(void *handle,const char *name,const void *caller) {
    calls.fetch_add(1);if(caller)callers.fetch_add(1);
    return original(handle,name,caller);
}
static int permissions(void *address) {
    // This also runs after the real IO hooks. Inspect actual mapping permissions,
    // not the guest's redirected proc view (which can intentionally be denied).
    register long x0 asm("x0")=AT_FDCWD;
    register long x1 asm("x1")=reinterpret_cast<long>("/proc/self/maps");
    register long x2 asm("x2")=O_RDONLY|O_CLOEXEC;
    register long x3 asm("x3")=0;
    register long x8 asm("x8")=__NR_openat;
    asm volatile("svc #0" : "+r"(x0) : "r"(x1),"r"(x2),"r"(x3),"r"(x8) : "memory","cc");
    if(x0<0)return -1;
    FILE *file=fdopen(static_cast<int>(x0),"re");
    if(!file){close(static_cast<int>(x0));return -1;}
    char line[1024],mode[5];unsigned long start,end;int result=-1;
    while(fgets(line,sizeof(line),file))if(sscanf(line,"%lx-%lx %4s",&start,&end,mode)==3 &&
            (uintptr_t)address>=start&&(uintptr_t)address<end) {
        result=(mode[0]=='r'?PROT_READ:0)|(mode[1]=='w'?PROT_WRITE:0)|(mode[2]=='x'?PROT_EXEC:0);break;
    }
    fclose(file);return result;
}
int main(int argc, char **argv) {
    setbuf(stdout,nullptr);
    if (argc == 2) {
        void *library=dlopen(argv[1],RTLD_NOW|RTLD_GLOBAL);
        if (!library) { printf("load failed: %s\n",dlerror());return 8; }
        auto start=reinterpret_cast<void (*)(int)>(dlsym(library,"_Z11startIOHooki"));
        if (!start) return 9;
        start(35);
        puts("Production IO hooks installed before lifecycle verification");
    }
    auto resolved=limbus_loader::resolve_dlsym_import((void *)dlsym);
    auto slot=resolved.slot;
    // Use the complete production gate, not just the ELF slot parser. AOSP
    // linkers with a synthetic soinfo legitimately return no dladdr owner.
    if(resolved.status!=limbus_loader::ImportStatus::ready||!slot||
            limbus_loader::resolve_dlsym_import((void *)main).status==limbus_loader::ImportStatus::ready)return 1;
    auto interpreter=getauxval(AT_BASE);
    if(limbus_loader::loader_contains(interpreter,(void *)main)||
            limbus_loader::loader_contains(interpreter,(void *)dlsym)||
            limbus_loader::loader_contains(interpreter,(void *)interpreter)||
            limbus_loader::loader_contains(0,resolved.original)||
            limbus_loader::loader_contains(interpreter,nullptr))return 6;
    const int before=permissions(slot);void *old=*slot;
    if(resolved.original!=old)return 7;
    auto expected=dlsym(RTLD_DEFAULT,"malloc");
    if(!expected||!old||before<0){printf("precheck malloc=%p original=%p permission=%d errno=%d\n",expected,old,before,errno);return 2;}
    Dl_info owner{};dladdr(old,&owner);printf("loader=%s verified=%s permission=%d\n",
            owner.dli_fname?owner.dli_fname:"no-dladdr-owner",limbus_loader::status_name(resolved.status),before);
    void *bad=nullptr;
    if(A64ReplaceImport(slot,(void *)main,(void *)replacement,&bad)||*slot!=old||permissions(slot)!=before)return 3;
    std::atomic<bool> running{true},ok{true};
    std::thread reader([&]{while(running.load())if(dlsym(RTLD_DEFAULT,"malloc")!=expected)ok=false;});
    A64HookMetrics metrics_before{},metrics_after{};A64ReadHookMetrics(&metrics_before);
    const bool patched=A64ReplaceImport(slot,old,(void *)replacement,(void **)&original);
    A64ReadHookMetrics(&metrics_after);
    for(int i=0;i<1000;++i)if(dlsym(RTLD_DEFAULT,"malloc")!=expected)ok=false;
    running=false;reader.join();
    if(!patched||!original||!ok||calls.load()<1000||callers.load()!=calls.load()||permissions(slot)!=before)return 4;
    if(metrics_after.relay_pages!=metrics_before.relay_pages||metrics_after.reused_slots!=metrics_before.reused_slots)return 10;
    if(dlsym(RTLD_DEFAULT,"bybus_deliberately_missing_symbol")!=nullptr||dlerror()==nullptr)return 5;
    puts("PASS: production loader ownership including missing dladdr, exact import, concurrent publication, original caller/results/errors and permissions");
    return 0;
}
