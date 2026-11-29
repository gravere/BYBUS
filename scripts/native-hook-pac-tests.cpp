#include "../third_party/virtualapp-upstream/lib/src/main/jni/Substrate/And64InlineHook.hpp"
#include <cstdio>
#include <cstring>
#include <cstdint>
#include <cstdlib>
#include <cerrno>
#include <sys/mman.h>
#include <sys/auxv.h>
#include <unistd.h>
#include <dlfcn.h>
#include <atomic>
#include <pthread.h>
static int (*original_value)()=nullptr;
static int replacement_value(){return original_value()+1;}
static void *(*original_dlsym)(void *,const char *)=nullptr;
static void *replacement_dlsym(void *handle,const char *name){return original_dlsym(handle,name);}

using Reader=long (*)(int,char *,size_t);
static Reader original_read=nullptr;
static long replacement_read(int fd,char *data,size_t size){return original_read(fd,data,size);}
struct ReadWork{Reader call;int fd;long result=-1;char byte=0;std::atomic<int> tid{0};};
static void *blocked_read(void *arg){auto *w=static_cast<ReadWork *>(arg);w->tid=gettid();w->result=w->call(w->fd,&w->byte,1);return nullptr;}
static bool live_return_check(){
 const size_t page=static_cast<size_t>(sysconf(_SC_PAGESIZE));
 auto code=static_cast<uint32_t *>(mmap(nullptr,page,PROT_READ|PROT_WRITE,MAP_PRIVATE|MAP_ANONYMOUS,-1,0));
 if(code==MAP_FAILED)return false;
 const uint32_t body[]={0xd28007e8u,0xd503201fu,0xd4000001u,0xd65f03c0u};
 memcpy(code,body,sizeof(body));__builtin___clear_cache(reinterpret_cast<char *>(code),reinterpret_cast<char *>(code+4));
 if(mprotect(code,page,PROT_READ|PROT_EXEC))return false;
 int fds[2];if(pipe(fds))return false;
 ReadWork work{reinterpret_cast<Reader>(code),fds[0]};pthread_t thread;
 if(pthread_create(&thread,nullptr,blocked_read,&work))return false;
 bool blocked=false;
 for(int i=0;i<100&&!blocked;i++){
  char path[96],state[128]{};snprintf(path,sizeof(path),"/proc/self/task/%d/wchan",work.tid.load());
  FILE *file=fopen(path,"re");if(file){fgets(state,sizeof(state),file);fclose(file);blocked=strstr(state,"pipe")!=nullptr;}
  if(!blocked)usleep(10000);
 }
 A64HookFunction(code,reinterpret_cast<void *>(replacement_read),reinterpret_cast<void **>(&original_read));
 char byte='x';write(fds[1],&byte,1);pthread_join(thread,nullptr);
 bool ok=blocked&&original_read&&work.result==1&&work.byte=='x'&&memcmp(code+1,body+1,12)==0;
 if(original_read){byte='y';write(fds[1],&byte,1);char out=0;ok&=work.call(fds[0],&out,1)==1&&out=='y';}
 close(fds[0]);close(fds[1]);return ok;
}

static bool provided_check(bool guarded){
 const size_t page=static_cast<size_t>(sysconf(_SC_PAGESIZE));
 auto code=static_cast<uint32_t *>(mmap(nullptr,page*2,PROT_READ|PROT_WRITE,MAP_PRIVATE|MAP_ANONYMOUS,-1,0));
 if(code==MAP_FAILED)return false;
 const uint32_t body[]={0xd503233fu,0x52800540u,0xd50323bfu,0xd65f03c0u};
 memcpy(code,body,sizeof(body));
 __builtin___clear_cache(reinterpret_cast<char *>(code),reinterpret_cast<char *>(code+4));
 if(mprotect(code,page,PROT_READ|PROT_EXEC|(guarded?0x10:0)))return false;
 auto buffer=reinterpret_cast<uint32_t *>(reinterpret_cast<char *>(code)+page);
 if(mprotect(buffer,page,PROT_READ|PROT_WRITE|PROT_EXEC))return false;
 auto replacement=reinterpret_cast<void *>(replacement_value);
 // Rejected before accessing a caller buffer outside direct-branch reach.
 void *far=reinterpret_cast<void *>(reinterpret_cast<uintptr_t>(code)+(uintptr_t(1)<<28));
 if(A64HookFunctionV(code,replacement,far,page)||memcmp(code,body,sizeof(body)))return false;
 if(A64HookFunctionV(code,replacement,buffer,4)||memcmp(code,body,sizeof(body)))return false;
 original_value=reinterpret_cast<int (*)()>(A64HookFunctionV(code,replacement,buffer,page));
 return original_value&&original_value()==42&&reinterpret_cast<int (*)()>(code)()==43&&
        code[0]==body[0]&&memcmp(code+2,body+2,8)==0;
}

int main(){
 const bool guarded=(getauxval(AT_HWCAP2)&(1UL<<17))!=0;
 printf("BTI guarded=%d\n",guarded);fflush(stdout);
 const uint32_t variants[][5]={
  {0xd503233fu,0x52800540u,0xd50323bfu,0xd65f03c0u,0xd503201fu},
  {0xd503237fu,0x52800540u,0xd50323ffu,0xd65f03c0u,0xd503201fu},
  {0xd503245fu,0xd503233fu,0x52800540u,0xd50323bfu,0xd65f03c0u},
  {0xd503245fu,0xd503237fu,0x52800540u,0xd50323ffu,0xd65f03c0u},
  {0xd503245fu,0x52800540u,0xd65f03c0u,0xd503201fu,0xd503201fu}
 };
 const size_t page=static_cast<size_t>(sysconf(_SC_PAGESIZE));
 for(int mode=0;mode<2;mode++) for(int i=0;i<5;i++){
  auto code=static_cast<uint32_t *>(mmap(nullptr,page,PROT_READ|PROT_WRITE,MAP_PRIVATE|MAP_ANONYMOUS,-1,0));
  if(code==MAP_FAILED)return 10;
  memcpy(code,variants[i],sizeof(variants[i]));
  __builtin___clear_cache(reinterpret_cast<char *>(code),reinterpret_cast<char *>(code+5));
  if(mprotect(code,page,PROT_READ|PROT_EXEC|((guarded&&mode)?0x10:0)))return 11;
  auto call=reinterpret_cast<int (*)()>(code);
  if(call()!=42)return 12;
  printf("guarded=%d variant=%d before=42\n",guarded&&mode,i);fflush(stdout);
  errno=EBUSY;A64HookFunction(code,reinterpret_cast<void *>(replacement_value),reinterpret_cast<void **>(&original_value));
  if(!original_value||errno!=EBUSY)return 13;
  if(call()!=43||original_value()!=42||code[0]!=variants[i][0]||memcmp(code+2,variants[i]+2,12))return 14;
  printf("variant=%d hooked=43 original=42 tail=unchanged\n",i);fflush(stdout);
 }
 if(!provided_check(false)||!provided_check(guarded))return 19;
 auto expected=dlsym(RTLD_DEFAULT,"malloc");
 A64HookFunction(reinterpret_cast<void *>(dlsym),reinterpret_cast<void *>(replacement_dlsym),reinterpret_cast<void **>(&original_dlsym));
 if(!original_dlsym||dlsym(RTLD_DEFAULT,"malloc")!=expected)return 20;
 if(!live_return_check())return 30;
 puts("PASS: PAC/BTI guarded and unguarded entries, caller buffers, platform dlsym and in-flight syscall return");return 0;
}
