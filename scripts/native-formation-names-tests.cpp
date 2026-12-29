#include <cassert>
#include <cstdint>
#include <cstring>
#include <iostream>
#include <sstream>
#include <string>

struct Unit {int k,v;};
static Unit terms[]={{0,101},{3,2}};
static int data=1,formation=2,items=3,declared=0,actual=0,mode=0;
static bool bad=false;
void* formation_list(void *obj,const char *getter,const char*){
 if(mode==1&&obj==&data&&!strcmp(getter,"get_KeywordsList"))return &items;
 if(mode==2&&obj==&formation&&!strcmp(getter,"GetNameTagList"))return &items;
 return nullptr;
}
void* list_field(void* obj,const char* key,const char* t){
 return mode==3&&obj==&data&&!strcmp(key,"_keywordsList")&&!strcmp(t,"Server.FormationNameElement")?&items:nullptr;
}
void* get_ref(void* obj,const char* key,const char* t){
 return mode==4 && obj==&data && !strcmp(key,"get_KeywordsList") &&
  !strcmp(t,"System.Collections.Generic.IReadOnlyList`1<Server.FormationNameElement>")?&items:nullptr;
}
bool get_int(void* obj,const char* key,int32_t& out){
 if(obj==&data&&!strcmp(key,"KeywordCounts")&&declared!=-2){out=declared;return true;}
 if(obj==&items&&!strcmp(key,"get_Count")){out=actual;return true;}
 return false;
}
void *formation_item(void* list,int32_t index,const char*){return list==&items&&index<2?&terms[index]:nullptr;}
bool int_field(void* entry,const char* key,int32_t& out){
 if(bad||!entry)return false;auto t=static_cast<Unit*>(entry);out=key[0]=='k'?t->k:t->v;return true;
}
#include "formation-read.inc"
int main(){
 assert(formation_name_parts(&data,&formation)=="[]");
 declared=2;assert(formation_name_parts(&data,&formation)=="null");
 declared=-2;assert(formation_name_parts(&data,&formation)=="null");
 for(mode=1;mode<=4;++mode){
   declared=actual=2;
   assert(formation_name_parts(&data,&formation)=="[{\"k\":0,\"v\":101},{\"k\":3,\"v\":2}]");
   declared=-2;assert(formation_name_parts(&data,&formation).size()>10);
   declared=0;assert(formation_name_parts(&data,&formation)=="null");
   declared=actual=0;assert(formation_name_parts(&data,&formation)=="[]");
   declared=actual=2;bad=true;assert(formation_name_parts(&data,&formation)=="null");bad=false;
   declared=actual=13;assert(formation_name_parts(&data,&formation)=="null");
   declared=actual=3;assert(formation_name_parts(&data,&formation)=="null");
 }
 std::cout<<"PASS 31 formation readback cases"<<std::endl;
}