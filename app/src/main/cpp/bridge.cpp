#include <jni.h>
#include <dlfcn.h>
#include <string>

// TDLib's legacy JSON interface. Load the ABI-specific library at runtime.
static void* library = nullptr;
static void* client = nullptr;
static void (*send_fn)(void*, const char*) = nullptr;
static const char* (*receive_fn)(void*, double) = nullptr;

extern "C" JNIEXPORT jboolean JNICALL
Java_org_prism_telegram_TdBridge_start(JNIEnv*, jclass) {
    if (client) return JNI_TRUE;
    library = dlopen("libtdjson.so", RTLD_NOW | RTLD_LOCAL);
    if (!library) return JNI_FALSE;
    auto create = reinterpret_cast<void* (*)()>(dlsym(library, "td_json_client_create"));
    send_fn = reinterpret_cast<void (*)(void*, const char*)>(dlsym(library, "td_json_client_send"));
    receive_fn = reinterpret_cast<const char* (*)(void*, double)>(dlsym(library, "td_json_client_receive"));
    if (!create || !send_fn || !receive_fn) {
        dlclose(library);
        library = nullptr;
        return JNI_FALSE;
    }
    client = create();
    if (!client) {
        dlclose(library);
        library = nullptr;
        return JNI_FALSE;
    }
    return JNI_TRUE;
}
extern "C" JNIEXPORT void JNICALL
Java_org_prism_telegram_TdBridge_send(JNIEnv* env, jclass, jbyteArray bytes) {
    if (!client) return;
    jsize n = env->GetArrayLength(bytes);
    std::string value(n, '\0');
    if (n) env->GetByteArrayRegion(bytes, 0, n, reinterpret_cast<jbyte*>(&value[0]));
    send_fn(client, value.c_str());
}
extern "C" JNIEXPORT jbyteArray JNICALL
Java_org_prism_telegram_TdBridge_receive(JNIEnv* env, jclass) {
    if (!client) return nullptr;
    const char* value = receive_fn(client, 1.0);
    if (!value) return nullptr;
    auto n = static_cast<jsize>(std::char_traits<char>::length(value));
    jbyteArray result = env->NewByteArray(n);
    env->SetByteArrayRegion(result, 0, n, reinterpret_cast<const jbyte*>(value));
    return result;
}
