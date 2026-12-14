package com.example.limbuszhcn.mods

import android.opengl.EGL14 as E
import android.opengl.GLES30 as G
import java.nio.ByteBuffer

/** Import-only decoder for Unity's native mobile texture blocks. Decode the
 * validated level on a private render target, without affecting the game or
 * sharing its EGL context. Uncompressed and desktop packs never initialize GL. */
internal class AndroidBlockTextures : PortableSkin.BlockDecoder, AutoCloseable {
    private var initialized=false
    private var display:android.opengl.EGLDisplay?=null
    private var context:android.opengl.EGLContext?=null
    private var surface:android.opengl.EGLSurface?=null
    private val textures=IntArray(2)
    private val framebuffer=IntArray(1)
    private var upload=ByteBuffer.allocate(0)
    private var readback=ByteBuffer.allocate(0)

    private fun prepare() {
        check(E.eglGetCurrentContext()==E.EGL_NO_CONTEXT)
        val d=E.eglGetDisplay(E.EGL_DEFAULT_DISPLAY)
        check(d!=E.EGL_NO_DISPLAY && E.eglInitialize(d,null,0,null,0))
        display=d
        val configs=arrayOfNulls<android.opengl.EGLConfig>(1)
        val attrs=intArrayOf(E.EGL_SURFACE_TYPE,E.EGL_PBUFFER_BIT,E.EGL_RENDERABLE_TYPE,0x40,E.EGL_NONE)
        check(E.eglChooseConfig(d,attrs,0,configs,0,1,IntArray(1),0))
        val config=requireNotNull(configs[0])
        context=E.eglCreateContext(d,config,E.EGL_NO_CONTEXT,intArrayOf(E.EGL_CONTEXT_CLIENT_VERSION,3,E.EGL_NONE),0)
        check(context!=E.EGL_NO_CONTEXT)
        surface=E.eglCreatePbufferSurface(d,config,intArrayOf(E.EGL_WIDTH,1,E.EGL_HEIGHT,1,E.EGL_NONE),0)
        check(surface!=E.EGL_NO_SURFACE && E.eglMakeCurrent(d,surface,surface,context))
        val program=G.glCreateProgram()
        val ok=IntArray(1)
        fun shader(kind:Int,code:String) {
            val handle=G.glCreateShader(kind)
            G.glShaderSource(handle,"#version 300 es\n"+code)
            G.glCompileShader(handle)
            G.glGetShaderiv(handle,G.GL_COMPILE_STATUS,ok,0)
            check(ok[0]==1)
            G.glAttachShader(program,handle)
            G.glDeleteShader(handle)
        }
        shader(G.GL_VERTEX_SHADER,"""
            void main() {
                vec2 p=vec2(gl_VertexID==1 ? 3.0 : -1.0,gl_VertexID==2 ? 3.0 : -1.0);
                gl_Position=vec4(p,0,1);
            }""")
        shader(G.GL_FRAGMENT_SHADER,"""
            precision highp float;
            uniform highp sampler2D pixels;
            out vec4 color;
            void main(){color=texelFetch(pixels,ivec2(gl_FragCoord.xy),0);}""")
        G.glLinkProgram(program)
        G.glGetProgramiv(program,G.GL_LINK_STATUS,ok,0)
        check(ok[0]==1)
        G.glUseProgram(program)
        G.glUniform1i(G.glGetUniformLocation(program,"pixels"),0)
        G.glDisable(G.GL_DITHER)
        G.glGenTextures(2,textures,0)
        G.glGenFramebuffers(1,framebuffer,0)
        G.glBindFramebuffer(G.GL_FRAMEBUFFER,framebuffer[0])
        check(G.glGetError()==G.GL_NO_ERROR)
        initialized=true
    }

    override fun decode(bytes:ByteArray,width:Int,height:Int,format:Int):ByteArray {
        require(width in 1..4096 && height in 1..4096 && width*height<=4194304)
        val internal=when(format) {
            34,45 -> G.GL_COMPRESSED_RGB8_ETC2
            46 -> G.GL_COMPRESSED_RGB8_PUNCHTHROUGH_ALPHA1_ETC2
            47 -> G.GL_COMPRESSED_RGBA8_ETC2_EAC
            // ASTC RGBA LDR square blocks, from 4x4 up to 12x12.
            in 48..59 -> intArrayOf(0x93B0,0x93B2,0x93B4,0x93B7,0x93BB,0x93BD)[(format-48)%6]
            else -> error("不支持的压缩纹理格式")
        }
        if(display==null)prepare()
        check(initialized)
        val size=width*height*4
        if(upload.capacity()<bytes.size)upload=ByteBuffer.allocateDirect(bytes.size)
        if(readback.capacity()<size)readback=ByteBuffer.allocateDirect(size)
        upload.clear()
        upload.put(bytes)
        upload.flip()
        readback.clear()
        G.glBindTexture(G.GL_TEXTURE_2D,textures[1])
        G.glTexImage2D(G.GL_TEXTURE_2D,0,G.GL_RGBA8,width,height,0,G.GL_RGBA,G.GL_UNSIGNED_BYTE,null)
        G.glFramebufferTexture2D(G.GL_FRAMEBUFFER,G.GL_COLOR_ATTACHMENT0,G.GL_TEXTURE_2D,textures[1],0)
        check(G.glCheckFramebufferStatus(G.GL_FRAMEBUFFER)==G.GL_FRAMEBUFFER_COMPLETE)
        G.glBindTexture(G.GL_TEXTURE_2D,textures[0])
        G.glTexParameteri(G.GL_TEXTURE_2D,G.GL_TEXTURE_MIN_FILTER,G.GL_NEAREST)
        G.glTexParameteri(G.GL_TEXTURE_2D,G.GL_TEXTURE_MAG_FILTER,G.GL_NEAREST)
        G.glCompressedTexImage2D(G.GL_TEXTURE_2D,0,internal,width,height,0,bytes.size,upload)
        check(G.glGetError()==G.GL_NO_ERROR){"设备不支持此压缩纹理"}
        G.glViewport(0,0,width,height)
        G.glDrawArrays(G.GL_TRIANGLES,0,3)
        G.glReadPixels(0,0,width,height,G.GL_RGBA,G.GL_UNSIGNED_BYTE,readback)
        check(G.glGetError()==G.GL_NO_ERROR)
        return ByteArray(size).also{readback.get(it)}
    }

    override fun close() {
        val d=display?:return
        if(context!=null && E.eglGetCurrentContext()==context)
            E.eglMakeCurrent(d,E.EGL_NO_SURFACE,E.EGL_NO_SURFACE,E.EGL_NO_CONTEXT)
        surface?.takeIf{it!=E.EGL_NO_SURFACE}?.let{E.eglDestroySurface(d,it)}
        context?.takeIf{it!=E.EGL_NO_CONTEXT}?.let{E.eglDestroyContext(d,it)}
        E.eglTerminate(d)
        display=null
        initialized=false
    }
}
