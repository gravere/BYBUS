#include "../third_party/virtualapp-upstream/lib/src/main/jni/Substrate/And64InlineHook.hpp"
#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/LimbusLoaderImport.h"
#include "../third_party/virtualapp-upstream/lib/src/main/jni/Foundation/Arm64Entry.h"
#include <cassert>
#include <cstdio>
#include <cstring>
#include <initializer_list>
#include <sys/mman.h>
#include <unistd.h>

static int replacement() { return 43; }
static int permissions(void *address) {
    FILE *f=fopen("/proc/self/maps","re"); assert(f);
    char line[1024],mode[5]; unsigned long begin,end; int result=-1;
    while(fgets(line,sizeof(line),f)) if(sscanf(line,"%lx-%lx %4s",&begin,&end,mode)==3 &&
            (uintptr_t)address>=begin && (uintptr_t)address<end) {
        result=(mode[0]=='r'?PROT_READ:0)|(mode[1]=='w'?PROT_WRITE:0)|(mode[2]=='x'?PROT_EXEC:0);break;
    }
    fclose(f);return result;
}
int main() {
    setbuf(stdout,nullptr);
    const size_t page=sysconf(_SC_PAGESIZE);
    // Old I/O preflight dereferenced renameat/renameat2/execve directly.
    // The new path can classify both wrapper shapes even on execute-only text;
    // it must refuse an unreadable neighbor, not dereference across the boundary.
    {
        auto code=(uint32_t *)mmap(nullptr,page*2,PROT_READ|PROT_WRITE,
                                   MAP_PRIVATE|MAP_ANONYMOUS,-1,0);
        assert(code!=MAP_FAILED);
        const uint32_t regular[5]={0xd503201f,0xd503201f,0xd503201f,0xd503201f,0xd65f03c0u};
        const uint32_t short_tail[5]={0x14000004u,0xd503201f,0xd503201f,0xd503201f,0xd65f03c0u};
        memcpy(code,regular,sizeof(regular));
        memcpy(code+8,short_tail,sizeof(short_tail));
        assert(!mprotect(code,page,PROT_EXEC));
        auto neighbor=(char *)code+page;
        assert(!mprotect(neighbor,page,PROT_NONE));
        uint32_t copy[5]{};
        assert(!A64ReadableExecutableRange(code,sizeof(regular)));
        assert(A64CopyEntryWords(code,copy,5) && arm64_entry_has_room(copy,5,5));
        assert(A64CopyEntryWords(code+8,copy,5) && !arm64_entry_has_room(copy,5,5));
        assert(!A64CopyEntryWords(neighbor,copy,1));
        assert(!A64CopyEntryWords((char *)neighbor-4,copy,2));
        assert(!A64CopyEntryWords(code,copy,6));
        assert(permissions(code)==PROT_EXEC && permissions(neighbor)==PROT_NONE);
        assert(!mprotect(code,page,PROT_READ|PROT_EXEC));
        assert(A64ReadableExecutableRange(code,sizeof(regular)));
        assert(!A64ReadableExecutableRange((char *)neighbor-4,8));
        assert(!munmap(code,page*2));
        puts("PASS: mapped Bionic wrapper preflight, XOM restoration and page boundary refusal");
    }
    for(bool landing : {false,true}) {
        auto code=(uint32_t *)mmap(nullptr,page*2,PROT_READ|PROT_WRITE,MAP_PRIVATE|MAP_ANONYMOUS,-1,0);
        assert(code!=MAP_FAILED);
        const uint32_t body[]={0xd503245fu,0x52800540u,0xd65f03c0u,0xd503201fu};
        memcpy(code,body,sizeof(body));
        __builtin___clear_cache((char *)code,(char *)(code+4));
        assert(!mprotect(code,page,PROT_EXEC));
        auto target=code+(landing?0:1);
        auto buffer=(char *)code+page;
        // Refusal after acquiring read permission must restore the entire segment.
        assert(!A64HookFunctionV(target,(void *)replacement,buffer,4));
        assert(permissions(code)==PROT_EXEC);
        void *original=nullptr;
        A64HookFunction(target,(void *)replacement,&original);
        A64HookMetrics metric{}; A64ReadHookMetrics(&metric);
        printf("xom landing=%d failure=%d original=%p permissions=%d\n",landing,metric.failure,original,permissions(code));
        assert(original && permissions(code)==PROT_EXEC);
        assert(((int(*)())original)()==42 && ((int(*)())target)()==43);
        assert(permissions(buffer)==(PROT_READ|PROT_WRITE));
        assert(!mprotect(code,page,PROT_READ|PROT_EXEC));
        assert(code[2]==body[2] && (!landing || code[0]==body[0]));
    }
    // ELF ownership validation needs executable membership, not readable code.
    auto image=(unsigned char *)mmap(nullptr,page*2,PROT_READ|PROT_WRITE,MAP_PRIVATE|MAP_ANONYMOUS,-1,0);
    auto eh=(Elf64_Ehdr *)image;
    memcpy(eh->e_ident,ELFMAG,SELFMAG);eh->e_ident[EI_CLASS]=ELFCLASS64;eh->e_ident[EI_DATA]=ELFDATA2LSB;
    eh->e_type=ET_DYN;eh->e_machine=EM_AARCH64;eh->e_phnum=2;eh->e_phoff=sizeof(*eh);eh->e_phentsize=sizeof(Elf64_Phdr);
    auto ph=(Elf64_Phdr *)(image+sizeof(*eh));
    ph[0].p_type=PT_LOAD;ph[0].p_flags=PF_R;ph[0].p_memsz=page;
    ph[1].p_type=PT_LOAD;ph[1].p_flags=PF_X;ph[1].p_vaddr=page;ph[1].p_memsz=page;
    assert(limbus_loader::loader_contains((uintptr_t)image,image+page));
    assert(!limbus_loader::loader_contains((uintptr_t)image,image));
    assert(!limbus_loader::loader_contains((uintptr_t)image,image+page*2));
    puts("PASS: execute-only hook success, refusal restoration, landing/tail, neighbor permissions and ELF ownership");
}
