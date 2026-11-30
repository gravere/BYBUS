#include "../third_party/virtualapp-upstream/lib/src/main/jni/Substrate/And64InlineHook.hpp"
#include <cstdio>
#include <cstring>
#include <cstdint>
#include <cerrno>
#include <sys/auxv.h>
#include <sys/mman.h>
#include <unistd.h>
#include <atomic>
#include <thread>

// Dedicated file-backed ELF text pages; no executable memfd/anonymous exception
// is needed on Android devices that forbid those mappings.
extern "C" uint32_t bybus_hook_banks[];
asm(".pushsection .text\n.balign 65536\n.global bybus_hook_banks\nbybus_hook_banks:\n"
    ".rept 4\n.rept 64\n.inst 0xd503245f,0xd503233f,0x52800540,0xd50323bf,0xd65f03c0,0xd503201f,0xd503201f,0xd503201f\n.endr\n.balign 65536\n.endr\n.popsection\n");

static int replacement() { return 43; }
static FILE *(*original_fopen)(const char *,const char *)=nullptr;
static bool redirect_guest=false;
static FILE *guest_fopen(const char *path,const char *mode) {
    if(redirect_guest&&(!strcmp(path,"/proc/self/maps")||!strcmp(path,"/proc/self/smaps"))) {
        errno=EACCES;return nullptr;
    }
    return original_fopen(path,mode);
}
static int guarded_flag(void *address) {
    FILE *file=original_fopen("/proc/self/smaps","re");
    if(!file)return -1;
    char line[1024],mode[5];unsigned long start,end;bool found=false;int result=-1;
    while(fgets(line,sizeof(line),file)) {
        if(sscanf(line,"%lx-%lx %4s",&start,&end,mode)==3)
            found=start<=(uintptr_t)address&&(uintptr_t)address<end;
        else if(found&&!strncmp(line,"VmFlags:",8)) {result=strstr(line," bt ")!=nullptr;break;}
    }
    fclose(file);return result;
}
static bool bank(bool redirected,bool guarded) {
    const size_t page=sysconf(_SC_PAGESIZE);
    static int bank_index=0;
    auto code=bybus_hook_banks+(bank_index++*65536/sizeof(uint32_t));
    const uint32_t body[]={0xd503245fu,0xd503233fu,0x52800540u,0xd50323bfu,0xd65f03c0u,0xd503201fu,0xd503201fu,0xd503201fu};
    if(mprotect(code,page,PROT_READ|PROT_EXEC|(guarded?0x10:0))){perror("mprotect");return false;}
    A64HookMetrics before{},after{};A64ReadHookMetrics(&before);
    redirect_guest=redirected;
    if(redirected&&fopen("/proc/self/maps","re")!=nullptr)return false;
    bool ok=true;
    std::atomic<bool> running{true}, concurrent_ok{true};
    std::thread reader;
    for(int i=0;i<64;i++) {
        void *original=nullptr;
        A64HookFunction(code+i*8,(void *)replacement,&original);
        if(!original||((int(*)())original)()!=42||((int(*)())(code+i*8))()!=43||
                memcmp(code+i*8+2,body+2,sizeof(body)-8)) {ok=false;break;}
        if(i==0)reader=std::thread([&,original]{
            while(running.load(std::memory_order_relaxed)) {
                if(((int(*)())code)()!=43||((int(*)())original)()!=42)
                    concurrent_ok.store(false,std::memory_order_relaxed);
            }
        });
    }
    running.store(false,std::memory_order_relaxed);
    if(reader.joinable())reader.join();
    ok &= concurrent_ok.load();
    A64ReadHookMetrics(&after);
    const auto reads=after.protection_reads-before.protection_reads;
    const auto pages=after.relay_pages-before.relay_pages;
    printf("guestRedirected=%d guarded=%d calls=%llu reads=%llu mapsUs=%llu protectionUs=%llu pages=%llu reused=%llu concurrent=%d\n",
            redirected,guarded,(unsigned long long)(after.calls-before.calls),(unsigned long long)reads,
            (unsigned long long)(after.maps_us-before.maps_us),
            (unsigned long long)(after.protection_us-before.protection_us),
            (unsigned long long)pages,(unsigned long long)(after.reused_slots-before.reused_slots),
            concurrent_ok.load());
    ok &= pages<=3 && after.reused_slots-before.reused_slots>=61;
    ok &= guarded_flag(code)==(int)guarded;
    if(getauxval(AT_HWCAP2)&((1UL<<17)|(1UL<<18)))ok &= reads==64;
    return ok;
}
int main() {
    bool bti=getauxval(AT_HWCAP2)&(1UL<<17);
    A64HookFunction((void *)fopen,(void *)guest_fopen,(void **)&original_fopen);
    if(!original_fopen)return 2;
    // A redirected guest view cannot hide relay allocations or change page flags
    // used internally by the hook engine. Every hook still reads fresh metadata.
    if(!bank(false,false)||!bank(true,false)||!bank(true,bti)||!bank(true,false))return 1;
    puts("PASS: live kernel mappings, bounded relay pages, concurrent published trampolines and page flags");
    return 0;
}
