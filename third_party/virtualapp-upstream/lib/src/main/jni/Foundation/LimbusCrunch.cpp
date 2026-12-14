// Offline texture adaptation. Decoder: crunch (Zlib), see crunch/crn_decomp.h.
#include <jni.h>
#include <vector>
#include <algorithm>
#include <cstdint>
#include "crunch/crn_decomp.h"

jbyteArray unpack_limbus_crunch(JNIEnv *env,jbyteArray input,jint width,jint height,jint levels,jboolean dxt5) {
    if(!input||width<1||height<1||width>8192||height>8192||levels<1||levels>14)return nullptr;
    const int length=env->GetArrayLength(input);if(length<16||length>256*1024*1024)return nullptr;
    std::vector<unsigned char> bytes(length);env->GetByteArrayRegion(input,0,length,reinterpret_cast<jbyte *>(bytes.data()));
    if(env->ExceptionCheck())return nullptr;
    crnd::crn_texture_info info;
    if(!crnd::crnd_get_texture_info(bytes.data(),bytes.size(),&info)||info.m_faces!=1||info.m_width!=static_cast<unsigned>(width)||
       info.m_height!=static_cast<unsigned>(height)||info.m_levels!=static_cast<unsigned>(levels)||
       info.m_format!=(dxt5?cCRNFmtDXT5:cCRNFmtDXT1))return nullptr;
    size_t total=0;int w=width,h=height;const unsigned block=dxt5?16:8;
    for(int i=0;i<levels;++i){total+=static_cast<size_t>((w+3)/4)*((h+3)/4)*block;w=std::max(1,w/2);h=std::max(1,h/2);}
    if(total>256*1024*1024)return nullptr;
    std::vector<unsigned char> output(total);
    auto context=crnd::crnd_unpack_begin(bytes.data(),bytes.size());if(!context)return nullptr;
    bool okay=true;size_t at=0;w=width;h=height;
    for(int i=0;i<levels&&okay;++i){unsigned pitch=((w+3)/4)*block;unsigned size=pitch*((h+3)/4);void *destination=output.data()+at;
        okay=crnd::crnd_unpack_level(context,&destination,size,pitch,i);at+=size;w=std::max(1,w/2);h=std::max(1,h/2);}
    crnd::crnd_unpack_end(context);if(!okay)return nullptr;
    jbyteArray result=env->NewByteArray(total);if(result)env->SetByteArrayRegion(result,0,total,reinterpret_cast<const jbyte *>(output.data()));return result;
}
