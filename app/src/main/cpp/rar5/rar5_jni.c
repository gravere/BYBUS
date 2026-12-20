#include "rar5_decoder.h"

#include <jni.h>

struct java_sink {
    JNIEnv *env;
    jobject object;
    jmethodID begin;
    jmethodID write;
    jmethodID end;
    jbyteArray buffer;
};

static int begin_member(void *context, const char *name, size_t length, int64_t size, int directory) {
    struct java_sink *sink = context;
    JNIEnv *env = sink->env;
    jbyteArray bytes = (*env)->NewByteArray(env, (jsize)length);
    if (!bytes)
        return 0;
    (*env)->SetByteArrayRegion(env, bytes, 0, (jsize)length, (const jbyte *)name);
    if (!(*env)->ExceptionCheck(env))
        (*env)->CallVoidMethod(env, sink->object, sink->begin, bytes, (jlong)size,
                               (jboolean)(directory ? JNI_TRUE : JNI_FALSE));
    (*env)->DeleteLocalRef(env, bytes);
    return !(*env)->ExceptionCheck(env);
}

static int write_member(void *context, const void *data, size_t length) {
    struct java_sink *sink = context;
    JNIEnv *env = sink->env;
    (*env)->SetByteArrayRegion(env, sink->buffer, 0, (jsize)length, (const jbyte *)data);
    if (!(*env)->ExceptionCheck(env))
        (*env)->CallVoidMethod(env, sink->object, sink->write, sink->buffer, (jint)length);
    return !(*env)->ExceptionCheck(env);
}

static int end_member(void *context) {
    struct java_sink *sink = context;
    (*sink->env)->CallVoidMethod(sink->env, sink->object, sink->end);
    return !(*sink->env)->ExceptionCheck(sink->env);
}

JNIEXPORT jint JNICALL
Java_com_example_limbuszhcn_mods_AndroidRar5Decoder_nativeDecodeRar5(JNIEnv *env, jobject self,
                                                                   jint fd, jobject staging) {
    (void)self;
    if (!staging)
        return 6;
    jclass type = (*env)->GetObjectClass(env, staging);
    if (!type)
        return 6;
    struct java_sink java = { .env = env, .object = staging };
    java.begin = (*env)->GetMethodID(env, type, "beginMember", "([BJZ)V");
    if (!java.begin)
        return 6;
    java.write = (*env)->GetMethodID(env, type, "writeMember", "([BI)V");
    if (!java.write)
        return 6;
    java.end = (*env)->GetMethodID(env, type, "endMember", "()V");
    if (!java.end)
        return 6;
    java.buffer = (*env)->NewByteArray(env, 64 * 1024);
    if (!java.buffer)
        return 6;
    const struct bybus_rar5_sink sink = {
        .begin = begin_member, .write = write_member, .end = end_member, .context = &java,
    };
    return (jint)bybus_rar5_decode(fd, &sink);
}
