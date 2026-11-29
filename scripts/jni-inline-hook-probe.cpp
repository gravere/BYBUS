#include "../third_party/virtualapp-upstream/lib/src/main/jni/Substrate/And64InlineHook.hpp"
#include <jni.h>
#include <atomic>
#include <pthread.h>
#include <sys/mman.h>
#include <unistd.h>
#include <cstring>
#include <cstdio>
#include <cerrno>

namespace {
using Reader = long (*)(int, char *, size_t);
Reader original_read = nullptr;
std::atomic<int> replacement_calls{0};
long replacement_read(int fd, char *bytes, size_t size) {
    ++replacement_calls; return original_read(fd, bytes, size);
}
struct Work { Reader function; int fd; long result=-99; char byte=0; std::atomic<int> tid{0}; };
void *blocked_read(void *value) {
    auto *work = static_cast<Work *>(value);
    work->tid = gettid(); work->result = work->function(work->fd, &work->byte, 1); return nullptr;
}
int replacement_value() { return 43; }
}

extern "C" JNIEXPORT jstring JNICALL Java_com_example_limbuszhcn_NativeSyscallProbe_hookVariantsCheck(JNIEnv *env, jclass) {
    const size_t page = static_cast<size_t>(sysconf(_SC_PAGESIZE));
    auto *code = static_cast<uint32_t *>(mmap(nullptr,page,PROT_READ|PROT_WRITE,MAP_PRIVATE|MAP_ANONYMOUS,-1,0));
    auto *buffer = static_cast<uint32_t *>(mmap(nullptr,page,PROT_READ|PROT_WRITE|PROT_EXEC,MAP_PRIVATE|MAP_ANONYMOUS,-1,0));
    if (code == MAP_FAILED || buffer == MAP_FAILED) return env->NewStringUTF("FAIL: variant mmap");
    const uint32_t wrapper[] = {0xd503245fu,0x52800540u,0xd65f03c0u}; // BTI c; mov w0,#42; ret
    memcpy(code,wrapper,sizeof(wrapper));
    __builtin___clear_cache(reinterpret_cast<char *>(code),reinterpret_cast<char *>(code+3));
    if (mprotect(code,page,PROT_READ|PROT_EXEC)) return env->NewStringUTF("FAIL: variant RX");
    auto replacement = reinterpret_cast<void *>(replacement_value);
    bool ok = !A64HookFunctionV(code,replacement,buffer,4) && memcmp(code,wrapper,sizeof(wrapper))==0;
    auto trampoline = reinterpret_cast<int (*)()>(A64HookFunctionV(code,replacement,buffer,page));
    ok &= trampoline && code[0]==wrapper[0] && (code[1]&0xfc000000u)==0x14000000u && code[2]==wrapper[2];
    if(trampoline) ok &= trampoline()==42 && reinterpret_cast<int (*)()>(code)()==43;
    return env->NewStringUTF(ok ? "PASS: BTI entry and tail preserved; caller trampoline and capacity checked" : "FAIL: BTI or caller trampoline");
}

extern "C" JNIEXPORT jstring JNICALL Java_com_example_limbuszhcn_NativeSyscallProbe_hookCheck(JNIEnv *env, jclass) {
    const size_t page = static_cast<size_t>(sysconf(_SC_PAGESIZE));
    auto *code = static_cast<uint32_t *>(mmap(nullptr, page, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS,-1,0));
    if (code==MAP_FAILED) return env->NewStringUTF("FAIL: mmap");
    // Same syscall-return offset as the affected libc wrapper: svc at +8,
    // a live thread returns at +12 while another installs the hook at +0.
    const uint32_t wrapper[] = {0xd28007e8u,0xd503201fu,0xd4000001u,0xd65f03c0u}; // mov x8,#63; nop; svc; ret
    memcpy(code,wrapper,sizeof(wrapper));
    __builtin___clear_cache(reinterpret_cast<char *>(code),reinterpret_cast<char *>(code+4));
    if (mprotect(code,page,PROT_READ|PROT_EXEC)) return env->NewStringUTF("FAIL: RX");
    int pipefd[2]; if(pipe(pipefd)) return env->NewStringUTF("FAIL: pipe");
    Work work{reinterpret_cast<Reader>(code),pipefd[0]}; pthread_t thread;
    if(pthread_create(&thread,nullptr,blocked_read,&work))return env->NewStringUTF("FAIL: thread");
    bool blocked=false;
    for(int i=0;i<100&&!blocked;++i) {
        const int tid=work.tid.load(); char path[96],state[128]{};
        snprintf(path,sizeof(path),"/proc/self/task/%d/wchan",tid);
        FILE *file=tid?fopen(path,"re"):nullptr;
        if(file){fgets(state,sizeof(state),file);fclose(file);blocked=strstr(state,"pipe")!=nullptr;}
        if(!blocked) usleep(10000);
    }
    errno=EBUSY;
    A64HookFunction(code,reinterpret_cast<void *>(replacement_read),reinterpret_cast<void **>(&original_read));
    bool ok=original_read && errno==EBUSY && (code[0]&0xfc000000u)==0x14000000u &&
        memcmp(code+1,wrapper+1,sizeof(wrapper)-4)==0;
    char byte='x';write(pipefd[1],&byte,1);pthread_join(thread,nullptr);
    ok &= work.result==1 && work.byte=='x';
    if(original_read){byte='y';write(pipefd[1],&byte,1);char output=0;
        ok &= work.function(pipefd[0],&output,1)==1 && output=='y' && replacement_calls.load()==1;}
    close(pipefd[0]);close(pipefd[1]);
    // Do not unmap a hooked function: its immutable trampoline retains the return address.
    return env->NewStringUTF(ok && blocked ? "PASS: blocked syscall returned through unchanged tail; atomic entry, original trampoline and errno verified" :
        !blocked ? "FAIL: could not prove syscall was blocked" : "FAIL: inline hook return path");
}
