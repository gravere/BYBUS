#pragma once
#include <elf.h>
#include <dlfcn.h>
#include <stdint.h>
#include <string.h>

// Read only the already loaded Android libdl image. No linker-list traversal,
// private offsets, executable allocation or file/section-table dependency.
namespace limbus_loader {
using Lookup = void *(*)(void *, const char *, const void *);

struct Image {
    uintptr_t base;
    const Elf64_Phdr *headers;
    size_t count;
    bool contains(uintptr_t address, size_t length, unsigned flags) const {
        if (!length || address > UINTPTR_MAX - length) return false;
        for (size_t i=0;i<count;++i) {
            const auto &p=headers[i];
            if (p.p_type!=PT_LOAD || (p.p_flags&flags)!=flags || p.p_vaddr>UINTPTR_MAX-base) continue;
            const auto start=base+p.p_vaddr;
            if (p.p_memsz<=UINTPTR_MAX-start && address>=start && address+length<=start+p.p_memsz) return true;
        }
        return false;
    }
    uintptr_t pointer(uintptr_t value, size_t size) const {
        if (value<=UINTPTR_MAX-base && contains(base+value,size,PF_R)) return base+value;
        return contains(value,size,PF_R)?value:0;
    }
};

inline void **dlsym_slot(void *public_dlsym) {
    Dl_info info{};
    if (!public_dlsym || !dladdr(public_dlsym,&info) || !info.dli_fbase || !info.dli_fname) return nullptr;
    const char *name=strrchr(info.dli_fname,'/');
    if (strcmp(name?name+1:info.dli_fname,"libdl.so")) return nullptr;
    const auto base=reinterpret_cast<uintptr_t>(info.dli_fbase);
    const auto *elf=reinterpret_cast<const Elf64_Ehdr *>(base);
    if (memcmp(elf->e_ident,ELFMAG,SELFMAG) || elf->e_ident[EI_CLASS]!=ELFCLASS64 ||
            elf->e_ident[EI_DATA]!=ELFDATA2LSB || elf->e_type!=ET_DYN || elf->e_machine!=EM_AARCH64 ||
            elf->e_phentsize!=sizeof(Elf64_Phdr) || !elf->e_phnum || elf->e_phnum>64 ||
            elf->e_phoff>4096 || elf->e_phoff+elf->e_phnum*sizeof(Elf64_Phdr)>4096) return nullptr;
    Image image{base,reinterpret_cast<const Elf64_Phdr *>(base+elf->e_phoff),elf->e_phnum};
    if (!image.contains(reinterpret_cast<uintptr_t>(public_dlsym),4,PF_R|PF_X)) return nullptr;
    const Elf64_Dyn *dynamic=nullptr; size_t dynamic_count=0;
    for(size_t i=0;i<image.count;++i) {
        const auto &p=image.headers[i];
        if(p.p_type==PT_DYNAMIC) {
            if(dynamic || p.p_memsz>65536 || p.p_memsz%sizeof(Elf64_Dyn)) return nullptr;
            const auto address=image.pointer(p.p_vaddr,p.p_memsz);
            if(!address)return nullptr;
            dynamic=reinterpret_cast<const Elf64_Dyn *>(address);dynamic_count=p.p_memsz/sizeof(Elf64_Dyn);
        }
    }
    uintptr_t symbols=0,strings=0,jumps=0,relocations=0;
    size_t string_size=0,jump_size=0,rela_size=0,symbol_entry=0,rela_entry=sizeof(Elf64_Rela);
    long jump_kind=0;bool terminated=false;
    for(size_t i=0;i<dynamic_count;++i) {
        const auto &d=dynamic[i];
        if(d.d_tag==DT_NULL){terminated=true;break;}
        switch(d.d_tag) {
            case DT_SYMTAB:symbols=d.d_un.d_ptr;break;
            case DT_STRTAB:strings=d.d_un.d_ptr;break;
            case DT_STRSZ:string_size=d.d_un.d_val;break;
            case DT_SYMENT:symbol_entry=d.d_un.d_val;break;
            case DT_JMPREL:jumps=d.d_un.d_ptr;break;
            case DT_PLTRELSZ:jump_size=d.d_un.d_val;break;
            case DT_PLTREL:jump_kind=d.d_un.d_val;break;
            case DT_RELA:relocations=d.d_un.d_ptr;break;
            case DT_RELASZ:rela_size=d.d_un.d_val;break;
            case DT_RELAENT:rela_entry=d.d_un.d_val;break;
        }
    }
    if(!terminated || symbol_entry!=sizeof(Elf64_Sym) || rela_entry!=sizeof(Elf64_Rela) ||
            !string_size || string_size>1048576)return nullptr;
    symbols=image.pointer(symbols,sizeof(Elf64_Sym));strings=image.pointer(strings,string_size);
    if(!symbols||!strings)return nullptr;
    void **slot=nullptr;
    const uintptr_t tables[]={jumps,relocations};const size_t sizes[]={jump_size,rela_size};
    for(int table=0;table<2;++table) {
        if(!sizes[table])continue;
        if((table==0&&jump_kind!=DT_RELA)||sizes[table]>1048576||sizes[table]%sizeof(Elf64_Rela))return nullptr;
        const auto address=image.pointer(tables[table],sizes[table]);if(!address)return nullptr;
        const auto *entries=reinterpret_cast<const Elf64_Rela *>(address);
        for(size_t i=0;i<sizes[table]/sizeof(Elf64_Rela);++i) {
            const auto &entry=entries[i];const auto type=ELF64_R_TYPE(entry.r_info);
            if(type!=R_AARCH64_JUMP_SLOT&&type!=R_AARCH64_GLOB_DAT)continue;
            const auto symbol_index=ELF64_R_SYM(entry.r_info);
            if(symbol_index>65536)return nullptr;
            const auto symbol_address=symbols+symbol_index*sizeof(Elf64_Sym);
            if(!image.contains(symbol_address,sizeof(Elf64_Sym),PF_R))return nullptr;
            const auto &symbol=*reinterpret_cast<const Elf64_Sym *>(symbol_address);
            constexpr char wanted[]="__loader_dlsym";
            if(symbol.st_name>string_size||sizeof(wanted)>string_size-symbol.st_name ||
                    memcmp(reinterpret_cast<const void *>(strings+symbol.st_name),wanted,sizeof(wanted)))continue;
            const auto target=image.pointer(entry.r_offset,sizeof(void *));
            if(!target || (target&(alignof(void *)-1)) || symbol.st_shndx!=SHN_UNDEF || entry.r_addend!=0) return nullptr;
            auto candidate=reinterpret_cast<void **>(target);
            if(slot&&slot!=candidate)return nullptr;
            slot=candidate;
        }
    }
    return slot;
}
} // namespace limbus_loader
