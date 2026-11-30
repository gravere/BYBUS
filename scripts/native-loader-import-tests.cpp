#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusLoaderImport.h"
#include "../third_party/virtualapp-upstream/lib/src/main/jni/Substrate/And64InlineHook.hpp"
#include <atomic>
#include <cstdio>
#include <thread>
#include <sys/mman.h>
#include <unistd.h>

static limbus_loader::Lookup original=nullptr;
static std::atomic<unsigned> calls{0},callers{0};
static void *replacement(void *handle,const char *name,const void *caller) {
    calls.fetch_add(1);if(caller)callers.fetch_add(1);
    return original(handle,name,caller);
}
static int permissions(void *address) {
    FILE *file=fopen("/proc/self/maps","re");if(!file)return -1;
    char line[1024],mode[5];unsigned long start,end;int result=-1;
    while(fgets(line,sizeof(line),file))if(sscanf(line,"%lx-%lx %4s",&start,&end,mode)==3 &&
            (uintptr_t)address>=start&&(uintptr_t)address<end) {
        result=(mode[0]=='r'?PROT_READ:0)|(mode[1]=='w'?PROT_WRITE:0)|(mode[2]=='x'?PROT_EXEC:0);break;
    }
    fclose(file);return result;
}
int main() {
    auto slot=limbus_loader::dlsym_slot((void *)dlsym);
    if(!slot||limbus_loader::dlsym_slot((void *)main))return 1;
    const int before=permissions(slot);void *old=*slot;
    auto expected=dlsym(RTLD_DEFAULT,"malloc");if(!expected||!old||before<0)return 2;
    Dl_info owner{};dladdr(old,&owner);printf("loader=%s permission=%d\n",owner.dli_fname,before);
    void *bad=nullptr;
    if(A64ReplaceImport(slot,(void *)main,(void *)replacement,&bad)||*slot!=old||permissions(slot)!=before)return 3;
    std::atomic<bool> running{true},ok{true};
    std::thread reader([&]{while(running.load())if(dlsym(RTLD_DEFAULT,"malloc")!=expected)ok=false;});
    const bool patched=A64ReplaceImport(slot,old,(void *)replacement,(void **)&original);
    for(int i=0;i<1000;++i)if(dlsym(RTLD_DEFAULT,"malloc")!=expected)ok=false;
    running=false;reader.join();
    if(!patched||!original||!ok||calls.load()<1000||callers.load()!=calls.load()||permissions(slot)!=before)return 4;
    if(dlsym(RTLD_DEFAULT,"bybus_deliberately_missing_symbol")!=nullptr||dlerror()==nullptr)return 5;
    puts("PASS: exact loaded libdl import, concurrent atomic publication, original caller/results/errors and permissions");
    return 0;
}
