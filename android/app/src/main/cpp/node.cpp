#include <jni.h>
#include <string>
#include <vector>
#include "node.h"

// Runs Node.js on the calling thread until its event loop ends.
extern "C" JNIEXPORT jint JNICALL
Java_com_qaseda_bot_Engine_runNode(JNIEnv *env, jclass, jobjectArray arguments) {
    const jsize count = env->GetArrayLength(arguments);
    // libuv requires all arguments to sit next to each other in memory.
    std::string block;
    std::vector<size_t> offsets;
    for (jsize i = 0; i < count; i++) {
        auto item = static_cast<jstring>(env->GetObjectArrayElement(arguments, i));
        const char *text = env->GetStringUTFChars(item, nullptr);
        offsets.push_back(block.size());
        block.append(text).push_back('\0');
        env->ReleaseStringUTFChars(item, text);
        env->DeleteLocalRef(item);
    }
    std::vector<char *> argv;
    for (size_t offset : offsets) argv.push_back(&block[offset]);
    argv.push_back(nullptr);
    return node::Start(count, argv.data());
}
