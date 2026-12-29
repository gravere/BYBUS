#pragma once
#include <android/bitmap.h>
#include <android/imagedecoder.h>
#include <dlfcn.h>
#include <fcntl.h>
#include <sys/stat.h>
#include <unistd.h>
#include <algorithm>
#include <memory>
#include <new>
#include <string>

// Optional NDK decoder. Android 8/9/10 keep the checked Java upload path.
// The file is selected by the active generation, never by a mod-supplied pathname.
namespace limbus_skin {
class DecodedPng {
    struct DecoderApi {
        void *lib=dlopen("libjnigraphics.so",RTLD_LOCAL|RTLD_NOW);
        using Create = int (*)(int,AImageDecoder **);
        using Drop = void (*)(AImageDecoder *);
        using Header = const AImageDecoderHeaderInfo *(*)(const AImageDecoder *);
        using Size = int32_t (*)(const AImageDecoderHeaderInfo *);
        using Format = int (*)(AImageDecoder *,int32_t);
        using Straight = int (*)(AImageDecoder *,bool);
        using Read = int (*)(AImageDecoder *,void *,size_t,size_t);
        template<class T> T get(const char *name) const {
            return lib?reinterpret_cast<T>(dlsym(lib,name)):nullptr;
        }
        Create create=get<Create>("AImageDecoder_createFromFd");
        Drop drop=get<Drop>("AImageDecoder_delete");
        Header header=get<Header>("AImageDecoder_getHeaderInfo");
        Size width=get<Size>("AImageDecoderHeaderInfo_getWidth");
        Size height=get<Size>("AImageDecoderHeaderInfo_getHeight");
        Format format=get<Format>("AImageDecoder_setAndroidBitmapFormat");
        Straight straight=get<Straight>("AImageDecoder_setUnpremultipliedRequired");
        Read read=get<Read>("AImageDecoder_decodeImage");
        bool ready() const {return create&&drop&&header&&width&&height&&format&&straight&&read;}
    };
public:
    std::unique_ptr<unsigned char[]> rgba;
    int32_t size=0;
    bool decode(const std::string &file,int w,int h) {
        if(w<1||w>4096||h<1||h>4096||w*h>4194304)return false;
        static const DecoderApi api;
        if(!api.ready())return false;
        struct Input {
            int fd;
            explicit Input(const char *file):fd(open(file,O_RDONLY|O_CLOEXEC|O_NOFOLLOW)){}
            ~Input(){if(fd>=0)close(fd);}
        } in(file.c_str());
        struct stat info{};
        if(in.fd<0||fstat(in.fd,&info)||!S_ISREG(info.st_mode)||info.st_size<24||info.st_size>32*1024*1024)return false;
        AImageDecoder *raw=nullptr;
        if(api.create(in.fd,&raw)!=0 || !raw)return false;
        std::unique_ptr<AImageDecoder,DecoderApi::Drop> decoder(raw,api.drop);
        const auto head=api.header(raw);
        if(!head || api.width(head)!=w || api.height(head)!=h ||
           api.format(raw,ANDROID_BITMAP_FORMAT_RGBA_8888)!=0 || api.straight(raw,true)!=0)return false;
        size=w*h*4;
        rgba.reset(new(std::nothrow) unsigned char[size_t(size)]);
        if(!rgba || api.read(raw,rgba.get(),size_t(w)*4,size_t(size))!=0)return false;
        // Unity RGBA32 starts at the bottom-left. Never invert the actor's rig.
        const auto stride=size_t(w)*4;
        for(int row=0;row<h/2;++row) {
            auto *first=rgba.get()+row*stride;
            std::swap_ranges(first,first+stride,rgba.get()+(h-1-row)*stride);
        }
        return true;
    }
};
}
